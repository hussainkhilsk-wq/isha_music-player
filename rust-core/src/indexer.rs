use std::fs;
use std::io;
use std::path::{Path, PathBuf};

const AUDIO_EXTENSIONS: &[&str] = &[
    "aac", "aif", "aiff", "alac", "flac", "m4a", "mp3", "ogg", "oga", "opus", "wav",
];
const CACHE_MAGIC: &[u8; 8] = b"RGMIDX01";

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct IndexedFile {
    pub path: PathBuf,
    pub size: u64,
    pub modified_unix_secs: u64,
}

pub fn scan_directory(root: &Path) -> io::Result<Vec<IndexedFile>> {
    let mut files = Vec::new();
    walk(root, &mut files)?;
    files.sort_by(|left, right| left.path.cmp(&right.path));
    Ok(files)
}

fn walk(directory: &Path, files: &mut Vec<IndexedFile>) -> io::Result<()> {
    let entries = match fs::read_dir(directory) {
        Ok(entries) => entries,
        Err(error) if error.kind() == io::ErrorKind::PermissionDenied => return Ok(()),
        Err(error) => return Err(error),
    };
    for entry in entries {
        let entry = entry?;
        let path = entry.path();
        let kind = entry.file_type()?;
        if kind.is_symlink() {
            continue;
        }
        if kind.is_dir() {
            let name = path
                .file_name()
                .and_then(|name| name.to_str())
                .unwrap_or("");
            if name.starts_with('.') || name.eq_ignore_ascii_case("Android") {
                continue;
            }
            walk(&path, files)?;
            continue;
        }
        let extension = path.extension().and_then(|ext| ext.to_str()).unwrap_or("");
        if !kind.is_file() || !AUDIO_EXTENSIONS.contains(&extension.to_ascii_lowercase().as_str()) {
            continue;
        }
        let metadata = entry.metadata()?;
        let modified_unix_secs = metadata
            .modified()
            .ok()
            .and_then(|time| time.duration_since(std::time::UNIX_EPOCH).ok())
            .map_or(0, |time| time.as_secs());
        files.push(IndexedFile {
            path,
            size: metadata.len(),
            modified_unix_secs,
        });
    }
    Ok(())
}

pub fn write_cache(path: &Path, files: &[IndexedFile]) -> io::Result<()> {
    let mut output = Vec::new();
    output.extend_from_slice(CACHE_MAGIC);
    output.extend_from_slice(&(files.len() as u32).to_le_bytes());
    for file in files {
        let path_bytes = file.path.to_string_lossy();
        output.extend_from_slice(
            &u32::try_from(path_bytes.len())
                .map_err(|_| io::Error::new(io::ErrorKind::InvalidData, "index path too long"))?
                .to_le_bytes(),
        );
        output.extend_from_slice(path_bytes.as_bytes());
        output.extend_from_slice(&file.size.to_le_bytes());
        output.extend_from_slice(&file.modified_unix_secs.to_le_bytes());
    }
    let temporary = path.with_extension("tmp");
    fs::write(&temporary, output)?;
    fs::rename(temporary, path)
}

pub fn read_cache(path: &Path) -> io::Result<Vec<IndexedFile>> {
    let bytes = fs::read(path)?;
    if bytes.len() < 12 || &bytes[..8] != CACHE_MAGIC {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "invalid music index cache",
        ));
    }
    let mut cursor = 8;
    let count = take_u32(&bytes, &mut cursor)? as usize;
    if count > 1_000_000 {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "music index is too large",
        ));
    }
    let mut files = Vec::with_capacity(count);
    for _ in 0..count {
        let path_len = take_u32(&bytes, &mut cursor)? as usize;
        let end = cursor
            .checked_add(path_len)
            .filter(|end| *end <= bytes.len())
            .ok_or_else(|| io::Error::new(io::ErrorKind::UnexpectedEof, "truncated music index"))?;
        let text = std::str::from_utf8(&bytes[cursor..end])
            .map_err(|error| io::Error::new(io::ErrorKind::InvalidData, error))?;
        cursor = end;
        files.push(IndexedFile {
            path: PathBuf::from(text),
            size: take_u64(&bytes, &mut cursor)?,
            modified_unix_secs: take_u64(&bytes, &mut cursor)?,
        });
    }
    if cursor != bytes.len() {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "trailing music index data",
        ));
    }
    Ok(files)
}

fn take_u32(bytes: &[u8], cursor: &mut usize) -> io::Result<u32> {
    let end = cursor
        .checked_add(4)
        .filter(|end| *end <= bytes.len())
        .ok_or_else(|| io::Error::new(io::ErrorKind::UnexpectedEof, "truncated music index"))?;
    let value = u32::from_le_bytes(
        bytes[*cursor..end]
            .try_into()
            .expect("checked four-byte slice"),
    );
    *cursor = end;
    Ok(value)
}

fn take_u64(bytes: &[u8], cursor: &mut usize) -> io::Result<u64> {
    let end = cursor
        .checked_add(8)
        .filter(|end| *end <= bytes.len())
        .ok_or_else(|| io::Error::new(io::ErrorKind::UnexpectedEof, "truncated music index"));
    let end = end?;
    let value = u64::from_le_bytes(
        bytes[*cursor..end]
            .try_into()
            .expect("checked eight-byte slice"),
    );
    *cursor = end;
    Ok(value)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn index_cache_round_trips_metadata() {
        let root = std::env::temp_dir().join(format!("rustglass-index-{}", std::process::id()));
        fs::create_dir_all(&root).expect("create temp directory");
        let track = IndexedFile {
            path: root.join("track.m4a"),
            size: 2048,
            modified_unix_secs: 123,
        };
        let cache = root.join("index.bin");
        write_cache(&cache, std::slice::from_ref(&track)).expect("write index");
        assert_eq!(read_cache(&cache).expect("read index"), vec![track]);
        fs::remove_dir_all(root).expect("remove temp directory");
    }
}

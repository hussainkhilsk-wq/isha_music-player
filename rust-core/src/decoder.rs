use std::fs::File;
use std::io;
use std::os::fd::FromRawFd;

use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::DecoderOptions;
use symphonia::core::errors::Error as DecodeError;
use symphonia::core::formats::FormatOptions;
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;

pub const OUTPUT_SAMPLE_RATE: u32 = 48_000;

pub struct DecodedTrack {
    pub samples: Vec<f32>,
    pub duration_ms: u64,
}

pub fn decode_fd(fd: i32, extension: &str) -> Result<DecodedTrack, String> {
    let duplicate = unsafe { libc::dup(fd) };
    if duplicate < 0 {
        return Err(io::Error::last_os_error().to_string());
    }
    let file = unsafe { File::from_raw_fd(duplicate) };
    let mut hint = Hint::new();
    let extension = extension.trim_start_matches('.');
    if !extension.is_empty() {
        hint.with_extension(extension);
    }
    let source = MediaSourceStream::new(Box::new(file), Default::default());
    let probed = symphonia::default::get_probe()
        .format(
            &hint,
            source,
            &FormatOptions::default(),
            &MetadataOptions::default(),
        )
        .map_err(|error| error.to_string())?;
    let mut format = probed.format;
    let params = format
        .default_track()
        .ok_or("audio file has no playable track")?
        .codec_params
        .clone();
    let track_id = format.default_track().expect("checked default track").id;
    let sample_rate = params
        .sample_rate
        .filter(|rate| *rate > 0)
        .ok_or("audio track has no sample rate")?;
    let mut decoder = symphonia::default::get_codecs()
        .make(&params, &DecoderOptions::default())
        .map_err(|error| error.to_string())?;
    let mut samples = Vec::new();

    loop {
        let packet = match format.next_packet() {
            Ok(packet) => packet,
            Err(DecodeError::IoError(error)) if error.kind() == io::ErrorKind::UnexpectedEof => {
                break
            }
            Err(DecodeError::ResetRequired) => {
                return Err("audio stream requires a decoder reset".into())
            }
            Err(error) => return Err(error.to_string()),
        };
        if packet.track_id() != track_id {
            continue;
        }
        let decoded = match decoder.decode(&packet) {
            Ok(decoded) => decoded,
            Err(DecodeError::DecodeError(_)) => continue,
            Err(error) => return Err(error.to_string()),
        };
        let channels = decoded.spec().channels.count();
        if channels == 0 {
            continue;
        }
        let mut buffer = SampleBuffer::<f32>::new(decoded.capacity() as u64, *decoded.spec());
        buffer.copy_interleaved_ref(decoded);
        for frame in buffer.samples().chunks(channels) {
            samples.push(frame[0]);
            samples.push(if channels > 1 { frame[1] } else { frame[0] });
        }
    }

    if sample_rate != OUTPUT_SAMPLE_RATE {
        samples = resample_stereo(&samples, sample_rate, OUTPUT_SAMPLE_RATE);
    }
    if samples.is_empty() {
        return Err("audio file decoded to no samples".into());
    }
    let duration_ms = samples.len() as u64 / 2 * 1_000 / u64::from(OUTPUT_SAMPLE_RATE);
    Ok(DecodedTrack {
        samples,
        duration_ms,
    })
}

fn resample_stereo(input: &[f32], input_rate: u32, output_rate: u32) -> Vec<f32> {
    let input_frames = input.len() / 2;
    let output_frames =
        (input_frames as u64 * u64::from(output_rate) / u64::from(input_rate)) as usize;
    let mut output = Vec::with_capacity(output_frames.saturating_mul(2));
    for frame in 0..output_frames {
        let source = frame as f64 * f64::from(input_rate) / f64::from(output_rate);
        let first = (source.floor() as usize).min(input_frames.saturating_sub(1));
        let second = (first + 1).min(input_frames.saturating_sub(1));
        let fraction = (source - first as f64) as f32;
        for channel in 0..2 {
            let a = input[first * 2 + channel];
            let b = input[second * 2 + channel];
            output.push(a + (b - a) * fraction);
        }
    }
    output
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resampler_preserves_duration_and_stereo_shape() {
        let output = resample_stereo(&vec![0.0; 44_100 * 2], 44_100, OUTPUT_SAMPLE_RATE);
        assert_eq!(output.len(), 48_000 * 2);
    }
}

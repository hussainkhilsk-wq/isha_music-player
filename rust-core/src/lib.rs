mod audio_out;
mod decoder;
mod dsp;
mod indexer;

use std::path::Path;
use std::sync::atomic::Ordering;
use std::sync::{Arc, OnceLock};

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, jstring};
use jni::JNIEnv;
use rustfft::num_complex::Complex32;
use rustfft::FftPlanner;

use audio_out::PlaybackState;

static PLAYER: OnceLock<Arc<PlaybackState>> = OnceLock::new();

fn player() -> Arc<PlaybackState> {
    PLAYER
        .get_or_init(|| Arc::new(PlaybackState::new()))
        .clone()
}

fn from_java(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Result<String, String> {
    env.get_string(value)
        .map(|value| value.into())
        .map_err(|error| error.to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeInit(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jboolean {
    match audio_out::initialize_output(player()) {
        Ok(()) => true as jboolean,
        Err(error) => {
            player().set_error(error);
            false as jboolean
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeLoad(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    fd: jint,
    extension: JString<'_>,
) -> jboolean {
    let extension = match from_java(&mut env, &extension) {
        Ok(extension) => extension,
        Err(error) => {
            player().set_error(error);
            return false as jboolean;
        }
    };
    match decoder::decode_fd(fd, &extension) {
        Ok(track) => {
            let state = player();
            state.install_samples(track.samples, track.duration_ms);
            state.set_error("");
            true as jboolean
        }
        Err(error) => {
            player().set_error(error);
            false as jboolean
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativePlay(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) {
    player().playing.store(true, Ordering::Release);
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativePause(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) {
    player().playing.store(false, Ordering::Release);
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeSeekToMs(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    milliseconds: jlong,
) {
    player().seek_ms(milliseconds.max(0) as u64);
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativePositionMs(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jlong {
    player().position_ms() as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeDurationMs(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jlong {
    player().duration_ms.load(Ordering::Acquire) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeIsPlaying(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jboolean {
    player().playing.load(Ordering::Acquire) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeSetEqBand(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    band: jint,
    gain_db: jfloat,
) {
    if band >= 0 {
        player().set_band(band as usize, gain_db);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeSetGain(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    gain: jfloat,
) {
    let gain = if gain.is_finite() {
        gain.clamp(0.0, 2.0)
    } else {
        1.0
    };
    player().gain_bits.store(gain.to_bits(), Ordering::Release);
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeSetSpeed(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    speed: jfloat,
) {
    let speed = if speed.is_finite() {
        speed.clamp(0.5, 2.0)
    } else {
        1.0
    };
    player()
        .speed_bits
        .store(speed.to_bits(), Ordering::Release);
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeSpectrum(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jni::sys::jfloatArray {
    let state = player();
    let samples = state.samples.load();
    let end = state
        .position_frames
        .load(Ordering::Acquire)
        .min(samples.len() / 2);
    let start = end.saturating_sub(2_048);
    let mut planner = FftPlanner::<f32>::new();
    let fft = planner.plan_fft_forward(1_024);
    let mut input: Vec<Complex32> = (0..1_024)
        .map(|index| {
            let sample = if end > 0 {
                let frame = (start + index).min(end - 1);
                (samples[frame * 2] + samples[frame * 2 + 1]) * 0.5
            } else {
                0.0
            };
            let window = 0.5 - 0.5 * (std::f32::consts::TAU * index as f32 / 1_023.0).cos();
            Complex32::new(sample * window, 0.0)
        })
        .collect();
    fft.process(&mut input);
    let mut spectrum = [0.0_f32; 16];
    for (index, bin) in input.iter().take(512).enumerate() {
        let band = ((index as f32 / 512.0).sqrt() * 16.0) as usize;
        if band < 16 {
            spectrum[band] += bin.norm();
        }
    }
    let peak = spectrum.iter().copied().fold(0.0_f32, f32::max).max(0.001);
    let normalized: Vec<f32> = spectrum
        .iter()
        .map(|value| (value / peak).clamp(0.0, 1.0))
        .collect();
    env.new_float_array(16)
        .and_then(|array| {
            env.set_float_array_region(&array, 0, &normalized)?;
            Ok(array.into_raw())
        })
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeScanDirectory(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    root: JString<'_>,
) -> jstring {
    let text = from_java(&mut env, &root)
        .and_then(|root| {
            indexer::scan_directory(Path::new(&root)).map_err(|error| error.to_string())
        })
        .map(|files| {
            files
                .into_iter()
                .map(|file| file.path.to_string_lossy().into_owned())
                .collect::<Vec<_>>()
                .join("\n")
        })
        .unwrap_or_default();
    env.new_string(text)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_rustglass_music_RustBridge_nativeLastError(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jstring {
    let error = player()
        .error
        .lock()
        .map(|error| error.clone())
        .unwrap_or_default();
    env.new_string(error)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

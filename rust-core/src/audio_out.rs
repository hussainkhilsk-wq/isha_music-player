use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};

use crate::decoder::OUTPUT_SAMPLE_RATE;
use arc_swap::ArcSwap;

pub struct PlaybackState {
    pub samples: ArcSwap<Vec<f32>>,
    pub position_frames: AtomicUsize,
    pub pending_seek_ms: AtomicU64,
    pub playing: AtomicBool,
    pub duration_ms: AtomicU64,
    pub speed_bits: AtomicU32,
    pub gain_bits: AtomicU32,
    pub bands_db: Mutex<[f32; 10]>,
    pub error: Mutex<String>,
}

impl PlaybackState {
    pub fn new() -> Self {
        Self {
            samples: ArcSwap::from_pointee(Vec::new()),
            position_frames: AtomicUsize::new(0),
            pending_seek_ms: AtomicU64::new(u64::MAX),
            playing: AtomicBool::new(false),
            duration_ms: AtomicU64::new(0),
            speed_bits: AtomicU32::new(1.0_f32.to_bits()),
            gain_bits: AtomicU32::new(1.0_f32.to_bits()),
            bands_db: Mutex::new([0.0; 10]),
            error: Mutex::new(String::new()),
        }
    }

    pub fn install_samples(&self, samples: Vec<f32>, duration_ms: u64) {
        self.samples.store(Arc::new(samples));
        self.position_frames.store(0, Ordering::Release);
        self.pending_seek_ms.store(u64::MAX, Ordering::Release);
        self.duration_ms.store(duration_ms, Ordering::Release);
        self.playing.store(true, Ordering::Release);
    }

    pub fn seek_ms(&self, milliseconds: u64) {
        self.pending_seek_ms.store(milliseconds, Ordering::Release);
    }

    pub fn position_ms(&self) -> u64 {
        self.position_frames.load(Ordering::Acquire) as u64 * 1_000 / u64::from(OUTPUT_SAMPLE_RATE)
    }

    pub fn set_band(&self, index: usize, gain_db: f32) {
        if index >= 10 || !gain_db.is_finite() {
            return;
        }
        if let Ok(mut bands) = self.bands_db.lock() {
            bands[index] = gain_db.clamp(-12.0, 12.0);
        }
    }

    pub fn set_error(&self, message: impl Into<String>) {
        if let Ok(mut error) = self.error.lock() {
            *error = message.into();
        }
    }
}

#[cfg(target_os = "android")]
mod oboe_output {
    use super::*;
    use crate::dsp::Equalizer10;
    use std::sync::OnceLock;

    use oboe::{
        AudioOutputCallback, AudioOutputStream, AudioOutputStreamSafe, AudioStreamAsync,
        AudioStreamBuilder, DataCallbackResult, Output, PerformanceMode, SharingMode, Stereo,
    };

    struct Callback {
        state: Arc<PlaybackState>,
        equalizer: Equalizer10,
        frame_position: f64,
        gain_snapshot: [f32; 10],
    }

    impl AudioOutputCallback for Callback {
        type FrameType = (f32, Stereo);

        fn on_audio_ready(
            &mut self,
            _stream: &mut dyn AudioOutputStreamSafe,
            output: &mut [(f32, f32)],
        ) -> DataCallbackResult {
            let samples = self.state.samples.load();
            let seek = self.state.pending_seek_ms.swap(u64::MAX, Ordering::AcqRel);
            if seek != u64::MAX {
                self.frame_position = seek as f64 * f64::from(OUTPUT_SAMPLE_RATE) / 1_000.0;
                self.state
                    .position_frames
                    .store(self.frame_position as usize, Ordering::Release);
            }
            if !self.state.playing.load(Ordering::Acquire) || samples.is_empty() {
                output.fill((0.0, 0.0));
                return DataCallbackResult::Continue;
            }
            if let Ok(bands) = self.state.bands_db.try_lock() {
                for (index, gain) in bands.iter().copied().enumerate() {
                    if (gain - self.gain_snapshot[index]).abs() > 0.01 {
                        self.equalizer.set_band(index, gain);
                        self.gain_snapshot[index] = gain;
                    }
                }
            }
            let gain = f32::from_bits(self.state.gain_bits.load(Ordering::Relaxed)).clamp(0.0, 2.0);
            let frames = samples.len() / 2;
            for frame_out in output.iter_mut() {
                let frame = self.frame_position as usize;
                if frame >= frames {
                    *frame_out = (0.0, 0.0);
                    self.state.playing.store(false, Ordering::Release);
                    continue;
                }
                let next = (frame + 1).min(frames - 1);
                let mix = (self.frame_position - frame as f64) as f32;
                let left = samples[frame * 2] + (samples[next * 2] - samples[frame * 2]) * mix;
                let right =
                    samples[frame * 2 + 1] + (samples[next * 2 + 1] - samples[frame * 2 + 1]) * mix;
                *frame_out = self.equalizer.process(left, right, gain);
                let speed =
                    f32::from_bits(self.state.speed_bits.load(Ordering::Relaxed)).clamp(0.5, 2.0);
                self.frame_position += f64::from(speed);
            }
            self.state
                .position_frames
                .store(self.frame_position as usize, Ordering::Release);
            DataCallbackResult::Continue
        }
    }

    type Stream = AudioStreamAsync<Output, Callback>;
    static STREAM: OnceLock<usize> = OnceLock::new();

    pub fn initialize(state: Arc<PlaybackState>) -> Result<(), String> {
        if STREAM.get().is_some() {
            return Ok(());
        }
        let mut stream = AudioStreamBuilder::default()
            .set_performance_mode(PerformanceMode::LowLatency)
            .set_sharing_mode(SharingMode::Shared)
            .set_sample_rate(OUTPUT_SAMPLE_RATE as i32)
            .set_channel_count::<Stereo>()
            .set_format::<f32>()
            .set_callback(Callback {
                state,
                equalizer: Equalizer10::new(OUTPUT_SAMPLE_RATE as f32),
                frame_position: 0.0,
                gain_snapshot: [0.0; 10],
            })
            .open_stream()
            .map_err(|error| error.to_string())?;
        stream.start().map_err(|error| error.to_string())?;
        // Keep the native callback stream alive until process shutdown.
        let raw_stream = Box::into_raw(Box::new(stream));
        if STREAM.set(raw_stream as usize).is_err() {
            unsafe {
                drop(Box::from_raw(raw_stream));
            }
        }
        Ok(())
    }
}

#[cfg(target_os = "android")]
pub fn initialize_output(state: Arc<PlaybackState>) -> Result<(), String> {
    oboe_output::initialize(state)
}

#[cfg(not(target_os = "android"))]
pub fn initialize_output(_state: Arc<PlaybackState>) -> Result<(), String> {
    Ok(())
}

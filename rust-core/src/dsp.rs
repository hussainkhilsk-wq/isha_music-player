use std::f32::consts::PI;

const FREQUENCIES: [f32; 10] = [
    31.0, 62.0, 125.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0,
];

#[derive(Clone, Copy)]
struct Biquad {
    b0: f32,
    b1: f32,
    b2: f32,
    a1: f32,
    a2: f32,
    z1: f32,
    z2: f32,
}

impl Biquad {
    fn peaking(sample_rate: f32, frequency: f32, gain_db: f32) -> Self {
        let frequency = frequency.min(sample_rate * 0.45);
        let gain = 10.0_f32.powf(gain_db / 40.0);
        let omega = 2.0 * PI * frequency / sample_rate;
        let alpha = omega.sin() / 2.0;
        let cosine = omega.cos();
        let a0 = 1.0 + alpha / gain;
        Self {
            b0: (1.0 + alpha * gain) / a0,
            b1: -2.0 * cosine / a0,
            b2: (1.0 - alpha * gain) / a0,
            a1: -2.0 * cosine / a0,
            a2: (1.0 - alpha / gain) / a0,
            z1: 0.0,
            z2: 0.0,
        }
    }

    #[inline]
    fn process(&mut self, input: f32) -> f32 {
        let output = input * self.b0 + self.z1;
        self.z1 = input * self.b1 + self.z2 - self.a1 * output;
        self.z2 = input * self.b2 - self.a2 * output;
        output
    }
}

pub struct Equalizer10 {
    sample_rate: f32,
    gains: [f32; 10],
    left: [Biquad; 10],
    right: [Biquad; 10],
    pub pulse_energy: f32,
}

impl Equalizer10 {
    pub fn new(sample_rate: f32) -> Self {
        let identity = Biquad::peaking(sample_rate, 1_000.0, 0.0);
        Self {
            sample_rate,
            gains: [0.0; 10],
            left: [identity; 10],
            right: [identity; 10],
            pulse_energy: 0.0,
        }
    }

    pub fn set_band(&mut self, band: usize, gain_db: f32) {
        if band >= self.gains.len() || !gain_db.is_finite() {
            return;
        }
        let gain_db = gain_db.clamp(-12.0, 12.0);
        self.gains[band] = gain_db;
        let filter = Biquad::peaking(self.sample_rate, FREQUENCIES[band], gain_db);
        self.left[band] = filter;
        self.right[band] = filter;
    }

    pub fn process(&mut self, mut left: f32, mut right: f32, gain: f32) -> (f32, f32) {
        for band in 0..10 {
            left = self.left[band].process(left);
            right = self.right[band].process(right);
        }
        left *= gain;
        right *= gain;
        self.pulse_energy = self.pulse_energy * 0.92 + (left.abs() + right.abs()) * 0.04;
        (left.clamp(-1.0, 1.0), right.clamp(-1.0, 1.0))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn flat_eq_preserves_stereo_audio() {
        let mut eq = Equalizer10::new(48_000.0);
        let (left, right) = eq.process(0.25, -0.5, 1.0);
        assert!((left - 0.25).abs() < 0.0001);
        assert!((right + 0.5).abs() < 0.0001);
    }

    #[test]
    fn bands_clamp_and_invalid_band_is_ignored() {
        let mut eq = Equalizer10::new(48_000.0);
        eq.set_band(0, 50.0);
        eq.set_band(10, 4.0);
        assert!(eq.process(0.1, 0.1, 1.0).0.is_finite());
    }
}

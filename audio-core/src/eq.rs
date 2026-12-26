//! Lightweight 10-band RBJ peaking biquad equalizer (shared by Windows & Android).
//! Runs on the `f32` pipeline AFTER the decoder and BEFORE the output sink.
//! When disabled the audio path is bypassed completely to preserve Bit-Perfect.

pub const BAND_FREQS: [f32; 10] = [
    31.0, 62.0, 125.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0,
];

pub const PRESET_FLAT: [f32; 10] = [0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0];
pub const PRESET_BASS_BOOST: [f32; 10] = [6.0, 5.0, 4.0, 2.5, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0];
pub const PRESET_VOCAL: [f32; 10] = [-1.5, -1.5, -0.5, 1.0, 2.5, 3.5, 2.5, 1.5, 0.5, 0.0];
/// Harman/JBL-inspired simulated profile (NOT an official JBL measurement):
/// tight controlled sub-bass/bass, forward clear mids, gently lifted airy treble.
pub const PRESET_HARMAN_JBL: [f32; 10] =
    [3.5, 3.0, 1.5, -0.5, -1.0, -0.5, 0.5, 1.5, 2.5, 2.0];

#[derive(Clone, Debug)]
struct Biquad {
    b0: f32,
    b1: f32,
    b2: f32,
    a1: f32,
    a2: f32,
    z1: [f32; 8],
    z2: [f32; 8],
}

impl Biquad {
    fn identity() -> Self {
        Self { b0: 1.0, b1: 0.0, b2: 0.0, a1: 0.0, a2: 0.0, z1: [0.0; 8], z2: [0.0; 8] }
    }

    fn peaking(freq: f32, gain_db: f32, q: f32, sample_rate: f32) -> Self {
        let f = freq.clamp(10.0, sample_rate * 0.45);
        let a = 10.0f32.powf(gain_db / 40.0);
        let w0 = 2.0 * std::f32::consts::PI * f / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / (2.0 * q.max(0.1));
        let a0 = 1.0 + alpha / a;
        Self {
            b0: (1.0 + alpha * a) / a0,
            b1: (-2.0 * cos_w0) / a0,
            b2: (1.0 - alpha * a) / a0,
            a1: (-2.0 * cos_w0) / a0,
            a2: (1.0 - alpha / a) / a0,
            z1: [0.0; 8],
            z2: [0.0; 8],
        }
    }

    #[inline]
    fn process(&mut self, x: f32, ch: usize) -> f32 {
        let c = ch.min(7);
        let y = self.b0 * x + self.z1[c];
        self.z1[c] = self.b1 * x - self.a1 * y + self.z2[c];
        self.z2[c] = self.b2 * x - self.a2 * y;
        y
    }

    fn reset(&mut self) {
        self.z1 = [0.0; 8];
        self.z2 = [0.0; 8];
    }
}

pub struct EqController {
    pub enabled: bool,
    pub preset: String,
    pub gains: [f32; 10],
    bands: Vec<Biquad>,
    cached_rate: u32,
    dirty: bool,
}

impl EqController {
    pub fn new() -> Self {
        Self {
            enabled: false,
            preset: "Flat".to_string(),
            gains: PRESET_FLAT,
            bands: (0..10).map(|_| Biquad::identity()).collect(),
            cached_rate: 0,
            dirty: true,
        }
    }

    pub fn preset_gains(name: &str) -> [f32; 10] {
        match name {
            "Bass Boost" => PRESET_BASS_BOOST,
            "Vocal" => PRESET_VOCAL,
            "Harman Target (JBL-inspired)" => PRESET_HARMAN_JBL,
            _ => PRESET_FLAT,
        }
    }

    pub fn set_preset(&mut self, name: &str) {
        self.preset = match name {
            "Bass Boost" => "Bass Boost",
            "Vocal" => "Vocal",
            "Harman Target (JBL-inspired)" => "Harman Target (JBL-inspired)",
            _ => "Flat",
        }
        .to_string();
        self.gains = Self::preset_gains(&self.preset);
        self.dirty = true;
    }

    pub fn set_gains(&mut self, gains: &[f32]) {
        for i in 0..10 {
            self.gains[i] = gains.get(i).copied().unwrap_or(0.0).clamp(-12.0, 12.0);
        }
        self.preset = "Custom".to_string();
        self.dirty = true;
    }

    pub fn reset_state(&mut self) {
        for b in &mut self.bands {
            b.reset();
        }
    }

    fn rebuild(&mut self, rate: u32) {
        let sr = rate.max(8_000) as f32;
        if self.cached_rate != rate || self.dirty {
            for (i, b) in self.bands.iter_mut().enumerate() {
                *b = Biquad::peaking(BAND_FREQS[i], self.gains[i], 1.1, sr);
            }
            self.cached_rate = rate;
            self.dirty = false;
        }
    }

    /// Processes interleaved f32 samples in place. Bypasses completely when disabled.
    pub fn process(&mut self, samples: &mut [f32], channels: usize, rate: u32) {
        if !self.enabled {
            return;
        }
        let ch = channels.max(1);
        self.rebuild(rate);
        let has_gain = self.gains.iter().any(|g| g.abs() > 0.01);
        if !has_gain {
            return;
        }
        for frame in samples.chunks_exact_mut(ch) {
            for c in 0..ch {
                let mut v = frame[c];
                for b in &mut self.bands {
                    v = b.process(v, c);
                }
                frame[c] = v.clamp(-1.0, 1.0);
            }
        }
    }
}

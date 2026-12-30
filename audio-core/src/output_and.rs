//! Android AAudio and direct USB Host DAC PCM / DoP stream output.

#[cfg(target_os = "android")]
mod imp {
    use crate::{OutputConfig, OutputDeviceDescriptor, OutputDeviceInfo};
    use std::collections::VecDeque;
    use std::ffi::c_void;
    use std::ptr;
    use std::thread;
    use std::time::{Duration, Instant};

    #[repr(C)]
    struct UsbFsBulkTransfer {
        ep: u32,
        len: u32,
        timeout: u32,
        data: *mut c_void,
    }

    // Linux ioctl number for USBDEVFS_BULK: _IOWR('U', 2, struct usbdevfs_bulktransfer)
    const USBDEVFS_BULK: libc::c_int = 0xC018_5502u32 as libc::c_int;

    #[derive(Clone, Debug)]
    pub struct UsbDacConfig {
        pub fd: i32,
        pub endpoint_out: u8,
        pub max_packet_size: u32,
        pub device_name: String,
        pub sample_rate_hz: u32,
        pub bit_depth: u32,
    }

    /// Direct USB-C DAC output bypassing Android's AudioFlinger mixer.
    pub struct DirectUsbDacOutput {
        config: UsbDacConfig,
        stream_rate_hz: u32,
        channels: u16,
        paced_frames: u64,
        pace_origin: Instant,
    }

    impl DirectUsbDacOutput {
        pub fn open(
            config: UsbDacConfig,
            stream_rate_hz: u32,
            channels: u16,
        ) -> Result<Self, String> {
            if config.fd < 0 {
                return Err("Invalid USB DAC file descriptor".to_string());
            }
            Ok(Self {
                config,
                stream_rate_hz: stream_rate_hz.max(8_000),
                channels: channels.max(1),
                paced_frames: 0,
                pace_origin: Instant::now(),
            })
        }

        pub fn output_info(&self) -> OutputDeviceInfo {
            OutputDeviceInfo {
                device_name: if self.config.device_name.is_empty() {
                    "USB DAC (Direct)".to_string()
                } else {
                    format!("{} (Direct USB)", self.config.device_name)
                },
                is_exclusive_or_direct: true,
                sample_rate_hz: self.stream_rate_hz,
                bit_depth: self.config.bit_depth,
                is_usb_dac: true,
                is_dop: false,
            }
        }

        pub fn supports_dop(&self) -> bool {
            self.config.bit_depth == 24 || self.config.bit_depth == 32
        }

        fn pace_frames(&mut self, frames: usize, src_rate: u32) {
            let target = Duration::from_secs_f64(
                (self.paced_frames + frames as u64) as f64 / src_rate.max(1) as f64,
            );
            let elapsed = self.pace_origin.elapsed();
            if target > elapsed {
                let wait = (target - elapsed).min(Duration::from_millis(20));
                if !wait.is_zero() {
                    thread::sleep(wait);
                }
            }
            self.paced_frames = self.paced_frames.saturating_add(frames as u64);
        }

        fn write_raw(&self, bytes: &mut [u8]) -> Result<(), String> {
            let chunk_cap = self.config.max_packet_size.max(512) as usize;
            let mut offset = 0usize;
            while offset < bytes.len() {
                let len = (bytes.len() - offset).min(chunk_cap);
                let mut transfer = UsbFsBulkTransfer {
                    ep: self.config.endpoint_out as u32,
                    len: len as u32,
                    timeout: 1000,
                    data: bytes[offset..offset + len].as_mut_ptr() as *mut c_void,
                };
                let ret = unsafe { libc::ioctl(self.config.fd, USBDEVFS_BULK, &mut transfer) };
                if ret < 0 {
                    return Err(format!(
                        "USB DAC write failed (errno={})",
                        std::io::Error::last_os_error()
                    ));
                }
                offset += len;
            }
            Ok(())
        }

        pub fn write_pcm_f32(
            &mut self,
            samples: &[f32],
            src_channels: u16,
            src_rate: u32,
            frames: usize,
        ) -> Result<usize, String> {
            if frames == 0 || src_channels == 0 {
                return Ok(0);
            }
            self.pace_frames(frames, src_rate.max(8_000));
            let src_ch = src_channels as usize;
            let dst_ch = self.channels as usize;
            let mut bytes = pack_f32_bytes(
                samples,
                frames,
                src_ch,
                dst_ch,
                self.config.bit_depth,
            );
            self.write_raw(&mut bytes)?;
            Ok(frames)
        }

        pub fn write_dop(
            &mut self,
            words: &[i32],
            channels: u16,
            frames: usize,
        ) -> Result<usize, String> {
            if frames == 0 || channels == 0 {
                return Ok(0);
            }
            if !self.supports_dop() || channels != self.channels {
                return Err("DoP requires a 24/32-bit USB DAC stream".to_string());
            }
            let total = frames * channels as usize;
            let mut bytes = Vec::with_capacity(total * 3);
            for i in 0..total {
                let w = (words.get(i).copied().unwrap_or(0) & 0x00FF_FFFF) as u32;
                if self.config.bit_depth == 32 {
                    bytes.extend_from_slice(&(w << 8).to_le_bytes());
                } else {
                    bytes.push((w & 0xFF) as u8);
                    bytes.push(((w >> 8) & 0xFF) as u8);
                    bytes.push(((w >> 16) & 0xFF) as u8);
                }
            }
            self.write_raw(&mut bytes)?;
            Ok(frames)
        }

        pub fn outstanding_frames(&self, _src_rate: u32) -> f64 {
            0.0
        }

        pub fn flush(&mut self) {
            self.paced_frames = 0;
            self.pace_origin = Instant::now();
        }

        pub fn stop(&mut self) {
            self.flush();
        }
    }

    fn pack_f32_bytes(
        samples: &[f32],
        frames: usize,
        src_ch: usize,
        dst_ch: usize,
        bit_depth: u32,
    ) -> Vec<u8> {
        match bit_depth {
            16 => {
                let mut out = Vec::with_capacity(frames * dst_ch * 2);
                for f in 0..frames {
                    for c in 0..dst_ch {
                        let sc = c.min(src_ch - 1);
                        let v = samples
                            .get(f * src_ch + sc)
                            .copied()
                            .unwrap_or(0.0)
                            .clamp(-1.0, 1.0);
                        let q = (v * 32_767.0).round() as i16;
                        out.extend_from_slice(&q.to_le_bytes());
                    }
                }
                out
            }
            24 => {
                let mut out = Vec::with_capacity(frames * dst_ch * 3);
                for f in 0..frames {
                    for c in 0..dst_ch {
                        let sc = c.min(src_ch - 1);
                        let v = samples
                            .get(f * src_ch + sc)
                            .copied()
                            .unwrap_or(0.0)
                            .clamp(-1.0, 1.0);
                        let q = (v * 8_388_607.0).round() as i32;
                        let b = q.to_le_bytes();
                        out.extend_from_slice(&b[0..3]);
                    }
                }
                out
            }
            _ => {
                let mut out = Vec::with_capacity(frames * dst_ch * 4);
                for f in 0..frames {
                    for c in 0..dst_ch {
                        let sc = c.min(src_ch - 1);
                        let v = samples
                            .get(f * src_ch + sc)
                            .copied()
                            .unwrap_or(0.0)
                            .clamp(-1.0, 1.0);
                        let q = (v as f64 * 2_147_483_647.0).round() as i32;
                        out.extend_from_slice(&q.to_le_bytes());
                    }
                }
                out
            }
        }
    }

    // --- AAudio C-ABI FFI (Android NDK API 26+) ---
    type AAudioStreamBuilder = c_void;
    type AAudioStream = c_void;
    type AAudioResult = i32;

    const AAUDIO_OK: AAudioResult = 0;
    const AAUDIO_FORMAT_PCM_I16: i32 = 1;
    const AAUDIO_FORMAT_PCM_FLOAT: i32 = 2;
    // Normal mixer path. Deliberately NOT LOW_LATENCY (12): with the default
    // USAGE_MEDIA and no session id, LOW_LATENCY makes AAudio open an
    // AUDIO_OUTPUT_FLAG_FAST | AUDIO_OUTPUT_FLAG_RAW track, which bypasses
    // AudioFlinger effects (OEM speaker bass/Dolby/DRC processing) and uses a
    // different volume curve, so phone-speaker playback sounds thin, bass-less
    // and slightly quieter than other music players (same issue SDL fixed in
    // SDL_aaudio.c). NONE keeps the regular mixer so playback matches Poweramp.
    const AAUDIO_PERFORMANCE_MODE_NONE: i32 = 10;

    #[link(name = "aaudio")]
    extern "C" {
        fn AAudio_createStreamBuilder(builder: *mut *mut AAudioStreamBuilder) -> AAudioResult;
        fn AAudioStreamBuilder_setSampleRate(builder: *mut AAudioStreamBuilder, sample_rate: i32);
        fn AAudioStreamBuilder_setChannelCount(
            builder: *mut AAudioStreamBuilder,
            channel_count: i32,
        );
        fn AAudioStreamBuilder_setFormat(builder: *mut AAudioStreamBuilder, format: i32);
        fn AAudioStreamBuilder_setPerformanceMode(builder: *mut AAudioStreamBuilder, mode: i32);
        fn AAudioStreamBuilder_setBufferCapacityInFrames(
            builder: *mut AAudioStreamBuilder,
            num_frames: i32,
        );
        fn AAudioStreamBuilder_openStream(
            builder: *mut AAudioStreamBuilder,
            stream: *mut *mut AAudioStream,
        ) -> AAudioResult;
        fn AAudioStreamBuilder_delete(builder: *mut AAudioStreamBuilder) -> AAudioResult;
        fn AAudioStream_requestStart(stream: *mut AAudioStream) -> AAudioResult;
        fn AAudioStream_requestPause(stream: *mut AAudioStream) -> AAudioResult;
        fn AAudioStream_requestFlush(stream: *mut AAudioStream) -> AAudioResult;
        fn AAudioStream_requestStop(stream: *mut AAudioStream) -> AAudioResult;
        fn AAudioStream_close(stream: *mut AAudioStream) -> AAudioResult;
        fn AAudioStream_getSampleRate(stream: *mut AAudioStream) -> i32;
        fn AAudioStream_getBufferCapacityInFrames(stream: *mut AAudioStream) -> i32;
        fn AAudioStream_write(
            stream: *mut AAudioStream,
            buffer: *const c_void,
            num_frames: i32,
            timeout_nanoseconds: i64,
        ) -> i32;
    }

    struct LinearResampler {
        channels: usize,
        step: f64,
        pos: f64,
        prev: Vec<f32>,
        initialized: bool,
    }

    impl LinearResampler {
        fn new(channels: usize, src_rate: u32, dst_rate: u32) -> Self {
            Self {
                channels: channels.max(1),
                step: src_rate.max(1) as f64 / dst_rate.max(1) as f64,
                pos: 0.0,
                prev: vec![0.0; channels.max(1)],
                initialized: false,
            }
        }

        fn reset(&mut self) {
            self.pos = 0.0;
            self.prev.iter_mut().for_each(|v| *v = 0.0);
            self.initialized = false;
        }

        fn push_frame(&mut self, frame: &[f32], out: &mut VecDeque<f32>) {
            if !self.initialized {
                for (c, v) in self.prev.iter_mut().enumerate() {
                    *v = frame.get(c).copied().unwrap_or(0.0);
                }
                self.initialized = true;
                self.pos = 0.0;
            }
            while self.pos < 1.0 {
                for c in 0..self.channels {
                    let a = self.prev[c];
                    let b = frame.get(c).copied().unwrap_or(0.0);
                    out.push_back(a + (b - a) * self.pos as f32);
                }
                self.pos += self.step;
            }
            self.pos -= 1.0;
            for c in 0..self.channels {
                self.prev[c] = frame.get(c).copied().unwrap_or(0.0);
            }
        }
    }

    /// Standard Android AAudio output when no external USB DAC is attached.
    pub struct AAudioOutput {
        stream: *mut AAudioStream,
        sample_rate_hz: u32,
        bit_depth: u32,
        use_float: bool,
        channels: u16,
        output_buf: Vec<u8>,
        staging: VecDeque<f32>,
        resampler: Option<LinearResampler>,
        buffer_capacity_frames: u32,
        written_since_flush: u64,
    }

    unsafe impl Send for AAudioOutput {}

    impl AAudioOutput {
        pub fn open(
            config: &OutputConfig,
            sample_rate_hz: u32,
            channels: u16,
            bit_depth: u32,
        ) -> Result<Self, String> {
            unsafe {
                let mut use_float = bit_depth > 16;
                let capacity = match config.buffer_preset.as_str() {
                    "Low" => 2048,
                    "High" => 8192,
                    _ => 4096,
                };
                let formats_to_try: &[i32] = if use_float {
                    &[AAUDIO_FORMAT_PCM_FLOAT]
                } else {
                    &[AAUDIO_FORMAT_PCM_I16, AAUDIO_FORMAT_PCM_FLOAT]
                };

                let mut stream: *mut AAudioStream = ptr::null_mut();
                let mut open_res = AAUDIO_OK;
                for &fmt in formats_to_try {
                    let mut builder: *mut AAudioStreamBuilder = ptr::null_mut();
                    let res = AAudio_createStreamBuilder(&mut builder);
                    if res != AAUDIO_OK || builder.is_null() {
                        return Err(format!("AAudio_createStreamBuilder failed: {res}"));
                    }
                    AAudioStreamBuilder_setSampleRate(builder, sample_rate_hz as i32);
                    AAudioStreamBuilder_setChannelCount(builder, channels.max(1) as i32);
                    AAudioStreamBuilder_setFormat(builder, fmt);
                    AAudioStreamBuilder_setPerformanceMode(
                        builder,
                        AAUDIO_PERFORMANCE_MODE_NONE,
                    );
                    AAudioStreamBuilder_setBufferCapacityInFrames(builder, capacity);

                    open_res = AAudioStreamBuilder_openStream(builder, &mut stream);
                    AAudioStreamBuilder_delete(builder);
                    if open_res == AAUDIO_OK && !stream.is_null() {
                        use_float = fmt == AAUDIO_FORMAT_PCM_FLOAT;
                        break;
                    }
                    stream = ptr::null_mut();
                }

                if open_res != AAUDIO_OK || stream.is_null() {
                    return Err(format!("AAudioStreamBuilder_openStream failed: {open_res}"));
                }

                let start_res = AAudioStream_requestStart(stream);
                if start_res != AAUDIO_OK {
                    AAudioStream_close(stream);
                    return Err(format!("AAudioStream_requestStart failed: {start_res}"));
                }

                let actual_rate = AAudioStream_getSampleRate(stream).max(8_000) as u32;
                let cap = AAudioStream_getBufferCapacityInFrames(stream);
                let buffer_capacity_frames = if cap > 0 { cap as u32 } else { capacity as u32 };
                let resampler = if actual_rate != sample_rate_hz {
                    Some(LinearResampler::new(
                        channels.max(1) as usize,
                        sample_rate_hz.max(8_000),
                        actual_rate,
                    ))
                } else {
                    None
                };

                Ok(Self {
                    stream,
                    sample_rate_hz: actual_rate,
                    bit_depth: if use_float { 32 } else { 16 },
                    use_float,
                    channels: channels.max(1),
                    output_buf: Vec::new(),
                    staging: VecDeque::new(),
                    resampler,
                    buffer_capacity_frames,
                    written_since_flush: 0,
                })
            }
        }

        pub fn output_info(&self) -> OutputDeviceInfo {
            OutputDeviceInfo {
                device_name: "AAudio".to_string(),
                is_exclusive_or_direct: false,
                sample_rate_hz: self.sample_rate_hz,
                bit_depth: self.bit_depth,
                is_usb_dac: false,
                is_dop: false,
            }
        }

        pub fn supports_dop(&self) -> bool {
            false
        }

        pub fn outstanding_frames(&self, _src_rate: u32) -> f64 {
            (self.written_since_flush.min(self.buffer_capacity_frames as u64)) as f64
        }

        pub fn flush(&mut self) {
            unsafe {
                let _ = AAudioStream_requestPause(self.stream);
                let _ = AAudioStream_requestFlush(self.stream);
                let _ = AAudioStream_requestStart(self.stream);
            }
            self.staging.clear();
            if let Some(r) = self.resampler.as_mut() {
                r.reset();
            }
            self.written_since_flush = 0;
        }

        pub fn stop(&mut self) {
            unsafe {
                let _ = AAudioStream_requestStop(self.stream);
            }
            self.staging.clear();
        }

        fn write_device_staging(&mut self) -> Result<(), String> {
            let ch = self.channels as usize;
            let frames = self.staging.len() / ch;
            if frames == 0 {
                return Ok(());
            }
            let elem_bytes = if self.use_float { 4 } else { 2 };
            self.output_buf.clear();
            self.output_buf.reserve(frames * ch * elem_bytes);
            if self.use_float {
                for &v in &self.staging {
                    self.output_buf.extend_from_slice(&v.clamp(-1.0, 1.0).to_le_bytes());
                }
            } else {
                for &v in &self.staging {
                    let q = (v.clamp(-1.0, 1.0) * 32_767.0).round() as i16;
                    self.output_buf.extend_from_slice(&q.to_le_bytes());
                }
            }
            let timeout_ns: i64 = 20_000_000; // 20ms
            let written = unsafe {
                AAudioStream_write(
                    self.stream,
                    self.output_buf.as_ptr() as *const c_void,
                    frames as i32,
                    timeout_ns,
                )
            };
            if written < 0 {
                return Err(format!("AAudioStream_write failed: {written}"));
            }
            let written_frames = (written as usize).min(frames);
            for _ in 0..(written_frames * ch) {
                self.staging.pop_front();
            }
            self.written_since_flush = self.written_since_flush.saturating_add(written_frames as u64);
            Ok(())
        }

        pub fn write_pcm_f32(
            &mut self,
            samples: &[f32],
            src_channels: u16,
            _src_rate: u32,
            frames: usize,
        ) -> Result<usize, String> {
            if frames == 0 || src_channels == 0 {
                return Ok(0);
            }
            let src_ch = src_channels as usize;
            let dst_ch = self.channels as usize;
            let capacity_frames = (self.buffer_capacity_frames as usize).max(1024) * 2;
            let mut consumed = 0usize;
            let mut frame_buf = vec![0.0f32; dst_ch];

            // Only accept new input when AAudio staging is mostly drained (ring buffer in worker
            // keeps the rest untouched).
            if self.staging.len() / dst_ch < capacity_frames / 2 {
                while consumed < frames {
                    if self.staging.len() / dst_ch >= capacity_frames {
                        break;
                    }
                    let base = consumed * src_ch;
                    for c in 0..dst_ch {
                        let sc = c.min(src_ch - 1);
                        frame_buf[c] = samples
                            .get(base + sc)
                            .copied()
                            .unwrap_or(0.0)
                            .clamp(-1.0, 1.0);
                    }
                    if let Some(resampler) = self.resampler.as_mut() {
                        resampler.push_frame(&frame_buf, &mut self.staging);
                    } else {
                        self.staging.extend(frame_buf.iter().copied());
                    }
                    consumed += 1;
                }
            }
            self.write_device_staging()?;
            Ok(consumed)
        }

        pub fn write_dop(
            &mut self,
            _words: &[i32],
            _channels: u16,
            _frames: usize,
        ) -> Result<usize, String> {
            Err("DoP is not supported on AAudio shared output".to_string())
        }
    }

    impl Drop for AAudioOutput {
        fn drop(&mut self) {
            unsafe {
                let _ = AAudioStream_requestStop(self.stream);
                let _ = AAudioStream_close(self.stream);
            }
        }
    }

    pub enum AndroidOutput {
        UsbDac(DirectUsbDacOutput),
        AAudio(AAudioOutput),
    }

    impl AndroidOutput {
        pub fn open(
            usb_dac: Option<UsbDacConfig>,
            config: &OutputConfig,
            sample_rate_hz: u32,
            channels: u16,
            bit_depth: u32,
        ) -> Result<Self, String> {
            if let Some(cfg) = usb_dac {
                if let Ok(dac) = DirectUsbDacOutput::open(cfg, sample_rate_hz, channels) {
                    return Ok(Self::UsbDac(dac));
                }
            }
            Ok(Self::AAudio(AAudioOutput::open(
                config,
                sample_rate_hz,
                channels,
                bit_depth,
            )?))
        }

        pub fn output_info(&self) -> OutputDeviceInfo {
            match self {
                Self::UsbDac(d) => d.output_info(),
                Self::AAudio(a) => a.output_info(),
            }
        }

        pub fn supports_dop(&self) -> bool {
            match self {
                Self::UsbDac(d) => d.supports_dop(),
                Self::AAudio(a) => a.supports_dop(),
            }
        }

        pub fn write_pcm_f32(
            &mut self,
            samples: &[f32],
            src_channels: u16,
            src_rate: u32,
            frames: usize,
        ) -> Result<usize, String> {
            match self {
                Self::UsbDac(d) => d.write_pcm_f32(samples, src_channels, src_rate, frames),
                Self::AAudio(a) => a.write_pcm_f32(samples, src_channels, src_rate, frames),
            }
        }

        pub fn write_dop(
            &mut self,
            words: &[i32],
            channels: u16,
            frames: usize,
        ) -> Result<usize, String> {
            match self {
                Self::UsbDac(d) => d.write_dop(words, channels, frames),
                Self::AAudio(a) => a.write_dop(words, channels, frames),
            }
        }

        pub fn outstanding_frames(&self, src_rate: u32) -> f64 {
            match self {
                Self::UsbDac(d) => d.outstanding_frames(src_rate),
                Self::AAudio(a) => a.outstanding_frames(src_rate),
            }
        }

        pub fn flush(&mut self) {
            match self {
                Self::UsbDac(d) => d.flush(),
                Self::AAudio(a) => a.flush(),
            }
        }

        pub fn stop(&mut self) {
            match self {
                Self::UsbDac(d) => d.stop(),
                Self::AAudio(a) => a.stop(),
            }
        }
    }

    /// Lists Android output routes: AAudio + attached Direct USB DAC (if any).
    pub fn list_output_devices(usb_dac_name: Option<&str>) -> Vec<OutputDeviceDescriptor> {
        let mut out = vec![OutputDeviceDescriptor {
            id: "android_aaudio".to_string(),
            name: "AAudio (Android AudioFlinger)".to_string(),
            is_default: usb_dac_name.is_none(),
            is_usb_dac: false,
            is_exclusive_capable: false,
        }];
        if let Some(name) = usb_dac_name {
            out.push(OutputDeviceDescriptor {
                id: "android_usb_dac".to_string(),
                name: format!("{name} (Direct USB)"),
                is_default: true,
                is_usb_dac: true,
                is_exclusive_capable: true,
            });
        }
        out
    }
}

#[cfg(target_os = "android")]
pub use imp::{list_output_devices, AndroidOutput, UsbDacConfig};

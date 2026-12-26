//! Android AAudio and direct USB Host DAC PCM stream output.

#[cfg(target_os = "android")]
mod imp {
    use crate::decoder::{PcmBuffer, PcmFrame};
    use crate::OutputDeviceInfo;
    use std::ffi::c_void;
    use std::ptr;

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

    /// Direct USB-C DAC PCM output bypassing Android's AudioFlinger mixer.
    pub struct DirectUsbDacOutput {
        config: UsbDacConfig,
    }

    impl DirectUsbDacOutput {
        pub fn open(config: UsbDacConfig) -> Result<Self, String> {
            if config.fd < 0 {
                return Err("Invalid USB DAC file descriptor".to_string());
            }
            Ok(Self { config })
        }

        pub fn output_info(&self) -> OutputDeviceInfo {
            OutputDeviceInfo {
                device_name: if self.config.device_name.is_empty() {
                    "USB DAC".to_string()
                } else {
                    self.config.device_name.clone()
                },
                is_exclusive_or_direct: true,
                sample_rate_hz: self.config.sample_rate_hz,
                bit_depth: self.config.bit_depth,
                is_usb_dac: true,
            }
        }

        pub fn write_pcm(&mut self, frame: &PcmFrame) -> Result<(), String> {
            if frame.frames == 0 {
                return Ok(());
            }

            let mut bytes = pack_pcm_bytes(&frame.buffer, self.config.bit_depth);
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
    }

    fn pack_pcm_bytes(buffer: &PcmBuffer, target_bit_depth: u32) -> Vec<u8> {
        match target_bit_depth {
            16 => {
                let mut out = Vec::with_capacity(buffer.len_samples() * 2);
                match buffer {
                    PcmBuffer::S16(v) => {
                        for &s in v {
                            out.extend_from_slice(&s.to_le_bytes());
                        }
                    }
                    PcmBuffer::S24(v) => {
                        for &s in v {
                            out.extend_from_slice(&((s >> 8) as i16).to_le_bytes());
                        }
                    }
                    PcmBuffer::S32(v) => {
                        for &s in v {
                            out.extend_from_slice(&((s >> 16) as i16).to_le_bytes());
                        }
                    }
                    PcmBuffer::F32(v) => {
                        for &s in v {
                            let q = (s.clamp(-1.0, 1.0) * 32_767.0).round() as i16;
                            out.extend_from_slice(&q.to_le_bytes());
                        }
                    }
                }
                out
            }
            24 => {
                let mut out = Vec::with_capacity(buffer.len_samples() * 3);
                match buffer {
                    PcmBuffer::S16(v) => {
                        for &s in v {
                            let b = ((s as i32) << 8).to_le_bytes();
                            out.extend_from_slice(&b[0..3]);
                        }
                    }
                    PcmBuffer::S24(v) => {
                        for &s in v {
                            let b = s.to_le_bytes();
                            out.extend_from_slice(&b[0..3]);
                        }
                    }
                    PcmBuffer::S32(v) => {
                        for &s in v {
                            let b = (s >> 8).to_le_bytes();
                            out.extend_from_slice(&b[0..3]);
                        }
                    }
                    PcmBuffer::F32(v) => {
                        for &s in v {
                            let q = (s.clamp(-1.0, 1.0) * 8_388_607.0).round() as i32;
                            let b = q.to_le_bytes();
                            out.extend_from_slice(&b[0..3]);
                        }
                    }
                }
                out
            }
            _ => {
                let mut out = Vec::with_capacity(buffer.len_samples() * 4);
                match buffer {
                    PcmBuffer::S16(v) => {
                        for &s in v {
                            out.extend_from_slice(&((s as i32) << 16).to_le_bytes());
                        }
                    }
                    PcmBuffer::S24(v) => {
                        for &s in v {
                            out.extend_from_slice(&(s << 8).to_le_bytes());
                        }
                    }
                    PcmBuffer::S32(v) => {
                        for &s in v {
                            out.extend_from_slice(&s.to_le_bytes());
                        }
                    }
                    PcmBuffer::F32(v) => {
                        for &s in v {
                            let q = (s.clamp(-1.0, 1.0) * 2_147_483_647.0).round() as i32;
                            out.extend_from_slice(&q.to_le_bytes());
                        }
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
    const AAUDIO_PERFORMANCE_MODE_LOW_LATENCY: i32 = 12;

    #[link(name = "aaudio")]
    extern "C" {
        fn AAudio_createStreamBuilder(builder: *mut *mut AAudioStreamBuilder) -> AAudioResult;
        fn AAudioStreamBuilder_setSampleRate(builder: *mut AAudioStreamBuilder, sample_rate: i32);
        fn AAudioStreamBuilder_setChannelCount(builder: *mut AAudioStreamBuilder, channel_count: i32);
        fn AAudioStreamBuilder_setFormat(builder: *mut AAudioStreamBuilder, format: i32);
        fn AAudioStreamBuilder_setPerformanceMode(builder: *mut AAudioStreamBuilder, mode: i32);
        fn AAudioStreamBuilder_openStream(
            builder: *mut AAudioStreamBuilder,
            stream: *mut *mut AAudioStream,
        ) -> AAudioResult;
        fn AAudioStreamBuilder_delete(builder: *mut AAudioStreamBuilder) -> AAudioResult;
        fn AAudioStream_requestStart(stream: *mut AAudioStream) -> AAudioResult;
        fn AAudioStream_requestStop(stream: *mut AAudioStream) -> AAudioResult;
        fn AAudioStream_close(stream: *mut AAudioStream) -> AAudioResult;
        fn AAudioStream_getSampleRate(stream: *mut AAudioStream) -> i32;
        fn AAudioStream_write(
            stream: *mut AAudioStream,
            buffer: *const c_void,
            num_frames: i32,
            timeout_nanoseconds: i64,
        ) -> i32;
    }

    /// Standard Android AAudio fallback output when no external USB DAC is attached.
    pub struct AAudioOutput {
        stream: *mut AAudioStream,
        sample_rate_hz: u32,
        bit_depth: u32,
        use_float: bool,
    }

    unsafe impl Send for AAudioOutput {}

    impl AAudioOutput {
        pub fn open(sample_rate_hz: u32, channels: u16, bit_depth: u32) -> Result<Self, String> {
            unsafe {
                let mut builder: *mut AAudioStreamBuilder = ptr::null_mut();
                let res = AAudio_createStreamBuilder(&mut builder);
                if res != AAUDIO_OK || builder.is_null() {
                    return Err(format!("AAudio_createStreamBuilder failed: {res}"));
                }

                let use_float = bit_depth > 16;
                AAudioStreamBuilder_setSampleRate(builder, sample_rate_hz as i32);
                AAudioStreamBuilder_setChannelCount(builder, channels.max(1) as i32);
                AAudioStreamBuilder_setFormat(
                    builder,
                    if use_float {
                        AAUDIO_FORMAT_PCM_FLOAT
                    } else {
                        AAUDIO_FORMAT_PCM_I16
                    },
                );
                AAudioStreamBuilder_setPerformanceMode(
                    builder,
                    AAUDIO_PERFORMANCE_MODE_LOW_LATENCY,
                );

                let mut stream: *mut AAudioStream = ptr::null_mut();
                let open_res = AAudioStreamBuilder_openStream(builder, &mut stream);
                AAudioStreamBuilder_delete(builder);

                if open_res != AAUDIO_OK || stream.is_null() {
                    return Err(format!("AAudioStreamBuilder_openStream failed: {open_res}"));
                }

                let start_res = AAudioStream_requestStart(stream);
                if start_res != AAUDIO_OK {
                    AAudioStream_close(stream);
                    return Err(format!("AAudioStream_requestStart failed: {start_res}"));
                }

                let actual_rate = AAudioStream_getSampleRate(stream).max(8_000) as u32;
                Ok(Self {
                    stream,
                    sample_rate_hz: actual_rate,
                    bit_depth: if use_float { 32 } else { 16 },
                    use_float,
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
            }
        }

        pub fn write_pcm(&mut self, frame: &PcmFrame) -> Result<(), String> {
            if frame.frames == 0 {
                return Ok(());
            }
            let timeout_ns: i64 = 100_000_000;
            if self.use_float {
                let mut f32_buf = Vec::with_capacity(frame.buffer.len_samples());
                match &frame.buffer {
                    PcmBuffer::S16(v) => {
                        for &s in v {
                            f32_buf.push(s as f32 / 32_768.0);
                        }
                    }
                    PcmBuffer::S24(v) => {
                        for &s in v {
                            f32_buf.push(s as f32 / 8_388_608.0);
                        }
                    }
                    PcmBuffer::S32(v) => {
                        for &s in v {
                            f32_buf.push(s as f32 / 2_147_483_648.0);
                        }
                    }
                    PcmBuffer::F32(v) => f32_buf.extend_from_slice(v),
                }
                let written = unsafe {
                    AAudioStream_write(
                        self.stream,
                        f32_buf.as_ptr() as *const c_void,
                        frame.frames as i32,
                        timeout_ns,
                    )
                };
                if written < 0 {
                    return Err(format!("AAudioStream_write failed: {written}"));
                }
            } else {
                let mut i16_buf = Vec::with_capacity(frame.buffer.len_samples());
                match &frame.buffer {
                    PcmBuffer::S16(v) => i16_buf.extend_from_slice(v),
                    PcmBuffer::S24(v) => {
                        for &s in v {
                            i16_buf.push((s >> 8) as i16);
                        }
                    }
                    PcmBuffer::S32(v) => {
                        for &s in v {
                            i16_buf.push((s >> 16) as i16);
                        }
                    }
                    PcmBuffer::F32(v) => {
                        for &s in v {
                            i16_buf.push((s.clamp(-1.0, 1.0) * 32_767.0).round() as i16);
                        }
                    }
                }
                let written = unsafe {
                    AAudioStream_write(
                        self.stream,
                        i16_buf.as_ptr() as *const c_void,
                        frame.frames as i32,
                        timeout_ns,
                    )
                };
                if written < 0 {
                    return Err(format!("AAudioStream_write failed: {written}"));
                }
            }
            Ok(())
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
            sample_rate_hz: u32,
            channels: u16,
            bit_depth: u32,
        ) -> Result<Self, String> {
            if let Some(cfg) = usb_dac {
                if let Ok(dac) = DirectUsbDacOutput::open(cfg) {
                    return Ok(Self::UsbDac(dac));
                }
            }
            Ok(Self::AAudio(AAudioOutput::open(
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

        pub fn write_pcm(&mut self, frame: &PcmFrame) -> Result<(), String> {
            match self {
                Self::UsbDac(d) => d.write_pcm(frame),
                Self::AAudio(a) => a.write_pcm(frame),
            }
        }
    }
}

#[cfg(target_os = "android")]
pub use imp::{AndroidOutput, UsbDacConfig};

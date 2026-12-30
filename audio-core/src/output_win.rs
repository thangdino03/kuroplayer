//! Windows WASAPI output (Exclusive bit-perfect + Shared with AUTOCONVERTPCM / Rust resampler fallback).
//!
//! Features:
//! - Render endpoint enumeration + explicit output device selection
//! - Shared mode `AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY`
//!   using the original source sample rate (no manual resampling), with a pure-Rust linear resampler
//!   fallback if the driver rejects the requested format
//! - Exclusive mode with 1:1 source format (24-bit packed in 32-bit container, 16/24-bit PCM)
//! - Strict HRESULT handling for `GetBuffer` / `ReleaseBuffer` / `GetCurrentPadding`
//! - `AvSetMmThreadCharacteristicsW("Pro Audio")` thread priority boost
//! - Buffer size presets Low / Medium / High
//! - DoP v1.1 24-bit word output for exclusive mode

#[cfg(windows)]
mod imp {
    use crate::{OutputConfig, OutputDeviceDescriptor, OutputDeviceInfo};
    use std::collections::VecDeque;
    use std::ptr;
    use std::slice;
    use windows::core::{GUID, PCWSTR};
    use windows::Win32::Devices::FunctionDiscovery::PKEY_Device_FriendlyName;
    use windows::Win32::Foundation::HANDLE;
    use windows::Win32::Media::Audio::{
        eConsole, eRender, IAudioClient, IAudioRenderClient, IMMDevice, IMMDeviceCollection,
        IMMDeviceEnumerator, MMDeviceEnumerator, AUDCLNT_E_BUFFER_TOO_LARGE,
        AUDCLNT_E_DEVICE_INVALIDATED, AUDCLNT_SHAREMODE_EXCLUSIVE, AUDCLNT_SHAREMODE_SHARED,
        AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM, AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY,
        DEVICE_STATE_ACTIVE, WAVEFORMATEX, WAVEFORMATEXTENSIBLE, WAVEFORMATEXTENSIBLE_0,
    };
    use windows::Win32::System::Com::{
        CoCreateInstance, CoInitializeEx, CoTaskMemFree, CoUninitialize, CLSCTX_ALL,
        COINIT_MULTITHREADED, STGM_READ,
    };
    use windows::Win32::System::Threading::{
        AvRevertMmThreadCharacteristics, AvSetMmThreadCharacteristicsW, AvSetMmThreadPriority,
        AVRT_PRIORITY_CRITICAL,
    };
    use windows::Win32::UI::Shell::PropertiesSystem::IPropertyStore;

    const WAVE_FORMAT_EXTENSIBLE_TAG: u16 = 0xFFFE;
    const WAVE_FORMAT_IEEE_FLOAT_TAG: u16 = 0x0003;
    const SUBTYPE_PCM: GUID = GUID::from_u128(0x00000001_0000_0010_8000_00aa00389b71);
    const SUBTYPE_IEEE_FLOAT: GUID = GUID::from_u128(0x00000003_0000_0010_8000_00aa00389b71);

    #[derive(Clone, Copy, PartialEq, Eq, Debug)]
    enum RenderFormat {
        Pcm16,
        Pcm24Packed,
        Pcm24In32,
        Pcm32,
        Float32,
    }

    impl RenderFormat {
        fn bytes_per_sample(self) -> usize {
            match self {
                Self::Pcm16 => 2,
                Self::Pcm24Packed => 3,
                Self::Pcm24In32 | Self::Pcm32 | Self::Float32 => 4,
            }
        }
    }

    struct ComGuard {
        should_uninit: bool,
    }

    impl ComGuard {
        unsafe fn init() -> Self {
            let hr = CoInitializeEx(None, COINIT_MULTITHREADED);
            Self {
                should_uninit: hr.is_ok(),
            }
        }
    }

    impl Drop for ComGuard {
        fn drop(&mut self) {
            if self.should_uninit {
                unsafe {
                    CoUninitialize();
                }
            }
        }
    }

    /// Linear-interpolation resampler used only when the driver rejects AUTOCONVERTPCM and
    /// the shared mix format rate/channel layout differs from the source stream.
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

    pub struct WasapiOutput {
        render_client: IAudioRenderClient,
        audio_client: IAudioClient,
        buffer_frame_count: u32,
        channels: u16,
        sample_rate_hz: u32,
        bit_depth: u32,
        render_format: RenderFormat,
        is_exclusive: bool,
        device_name: String,
        is_usb_dac: bool,
        mm_task_handle: Option<HANDLE>,
        staging: VecDeque<f32>,
        staging_capacity_frames: usize,
        resampler: Option<LinearResampler>,
        // Dropped last so all COM interfaces are released before CoUninitialize().
        _com_guard: ComGuard,
    }

    impl WasapiOutput {
        pub fn open(
            config: &OutputConfig,
            requested_rate_hz: u32,
            requested_channels: u16,
            requested_bit_depth: u32,
            require_exclusive: bool,
        ) -> Result<Self, String> {
            unsafe {
                let com_guard = ComGuard::init();

                // Boost this audio worker thread to Pro Audio MMCSS class (best effort).
                let mut task_index = 0u32;
                let pro_audio_wide: Vec<u16> =
                    "Pro Audio\0".encode_utf16().collect();
                let mm_task_handle = AvSetMmThreadCharacteristicsW(
                    PCWSTR(pro_audio_wide.as_ptr()),
                    &mut task_index,
                )
                .ok();
                if let Some(handle) = mm_task_handle {
                    let _ = AvSetMmThreadPriority(handle, AVRT_PRIORITY_CRITICAL);
                }

                let enumerator: IMMDeviceEnumerator =
                    CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
                        .map_err(|e| format!("WASAPI MMDeviceEnumerator failed: {e}"))?;

                let device = if config.device_id.trim().is_empty() {
                    enumerator
                        .GetDefaultAudioEndpoint(eRender, eConsole)
                        .map_err(|e| format!("WASAPI GetDefaultAudioEndpoint failed: {e}"))?
                } else {
                    let wide: Vec<u16> = config
                        .device_id
                        .encode_utf16()
                        .chain(std::iter::once(0))
                        .collect();
                    match enumerator.GetDevice(PCWSTR(wide.as_ptr())) {
                        Ok(d) => d,
                        Err(_) => enumerator
                            .GetDefaultAudioEndpoint(eRender, eConsole)
                            .map_err(|e| format!("WASAPI GetDefaultAudioEndpoint failed: {e}"))?,
                    }
                };

                let friendly_name = device_friendly_name(&device)
                    .unwrap_or_else(|| "WASAPI Output".to_string());
                let lower_name = friendly_name.to_ascii_lowercase();
                let is_usb_dac = lower_name.contains("usb")
                    || lower_name.contains("dac")
                    || lower_name.contains("external");

                let mut audio_client: IAudioClient = device
                    .Activate(CLSCTX_ALL, None)
                    .map_err(|e| format!("WASAPI Activate IAudioClient failed: {e}"))?;

                let channels = requested_channels.max(1);
                let target_rate = requested_rate_hz.max(8_000);
                let target_bits = match requested_bit_depth {
                    16 => 16u16,
                    24 => 24u16,
                    32 => 32u16,
                    _ => 24u16,
                };
                let hns_preferred = buffer_duration_hns(&config.buffer_preset);

                // 1) Exclusive mode with 1:1 source sample rate, trying native bit depth first
                // then lossless zero-padded containers (24-packed -> 24-in-32 -> 32-bit PCM).
                let candidates: Vec<(u16, u16, RenderFormat)> = match target_bits {
                    16 => vec![
                        (16, 16, RenderFormat::Pcm16),
                        (24, 24, RenderFormat::Pcm24Packed),
                        (24, 32, RenderFormat::Pcm24In32),
                        (32, 32, RenderFormat::Pcm32),
                    ],
                    24 => vec![
                        (24, 32, RenderFormat::Pcm24In32),
                        (24, 24, RenderFormat::Pcm24Packed),
                        (32, 32, RenderFormat::Pcm32),
                    ],
                    _ => vec![
                        (32, 32, RenderFormat::Pcm32),
                        (24, 32, RenderFormat::Pcm24In32),
                        (24, 24, RenderFormat::Pcm24Packed),
                    ],
                };
                let mut exclusive_ok = false;
                let mut exclusive_bits = target_bits as u32;
                let mut exclusive_format = RenderFormat::Pcm16;
                let mut last_ex_err = String::new();

                const AUDCLNT_E_BUFFER_SIZE_NOT_ALIGNED: windows::core::HRESULT =
                    windows::core::HRESULT(0x88890019_u32 as _);

                if config.exclusive {
                    let mut default_period: i64 = 0;
                    let mut min_period: i64 = 0;
                    let _ = audio_client.GetDevicePeriod(
                        Some(&mut default_period),
                        Some(&mut min_period),
                    );
                    let mut durations = Vec::new();
                    if min_period > 0 {
                        durations.push(min_period);
                    }
                    if default_period > 0 && !durations.contains(&default_period) {
                        durations.push(default_period);
                    }
                    for fallback in [hns_preferred, 500_000i64, 200_000, 100_000] {
                        if fallback > 0 && !durations.contains(&fallback) {
                            durations.push(fallback);
                        }
                    }
                    'cand: for &(v_bits, c_bits, fmt) in &candidates {
                        let wf_exclusive =
                            build_pcm_extensible_container(target_rate, channels, v_bits, c_bits);
                        if let Err(e) = audio_client
                            .IsFormatSupported(
                                AUDCLNT_SHAREMODE_EXCLUSIVE,
                                &wf_exclusive.Format,
                                None,
                            )
                            .ok()
                        {
                            last_ex_err = format!(
                                "EX fail: step=IsFormatSupported, err=0x{:08X}, fmt={}/{}/{}/{}, buf=0",
                                e.code().0 as u32,
                                target_rate,
                                c_bits,
                                v_bits,
                                channels
                            );
                            eprintln!("{last_ex_err}");
                            continue;
                        }
                        for &hns in &durations {
                            match audio_client.Initialize(
                                AUDCLNT_SHAREMODE_EXCLUSIVE,
                                0,
                                hns,
                                hns,
                                &wf_exclusive.Format,
                                None,
                            ) {
                                Ok(()) => {
                                    exclusive_ok = true;
                                    exclusive_bits = v_bits as u32;
                                    exclusive_format = fmt;
                                    break 'cand;
                                }
                                Err(e) if e.code() == AUDCLNT_E_BUFFER_SIZE_NOT_ALIGNED => {
                                    if let Ok(aligned_frames) = audio_client.GetBufferSize() {
                                        let aligned_hns = ((10_000_000.0 * aligned_frames as f64
                                            / target_rate as f64)
                                            + 0.5)
                                            as i64;
                                        if let Ok(re_client) =
                                            device.Activate::<IAudioClient>(CLSCTX_ALL, None)
                                        {
                                            match re_client.Initialize(
                                                AUDCLNT_SHAREMODE_EXCLUSIVE,
                                                0,
                                                aligned_hns,
                                                aligned_hns,
                                                &wf_exclusive.Format,
                                                None,
                                            ) {
                                                Ok(()) => {
                                                    audio_client = re_client;
                                                    exclusive_ok = true;
                                                    exclusive_bits = v_bits as u32;
                                                    exclusive_format = fmt;
                                                    break 'cand;
                                                }
                                                Err(e2) => {
                                                    last_ex_err = format!(
                                                        "EX fail: step=Initialize(realign), err=0x{:08X}, fmt={}/{}/{}/{}, buf={}",
                                                        e2.code().0 as u32,
                                                        target_rate,
                                                        c_bits,
                                                        v_bits,
                                                        channels,
                                                        aligned_frames
                                                    );
                                                    eprintln!("{last_ex_err}");
                                                }
                                            }
                                        }
                                    }
                                }
                                Err(e) => {
                                    last_ex_err = format!(
                                        "EX fail: step=Initialize, err=0x{:08X}, fmt={}/{}/{}/{}, buf=0",
                                        e.code().0 as u32,
                                        target_rate,
                                        c_bits,
                                        v_bits,
                                        channels
                                    );
                                    eprintln!("{last_ex_err}");
                                }
                            }
                        }
                    }
                }

                if require_exclusive && !exclusive_ok {
                    if let Some(handle) = mm_task_handle {
                        let _ = AvRevertMmThreadCharacteristics(handle);
                    }
                    let msg = if last_ex_err.is_empty() {
                        format!(
                            "EX fail: step=Initialize, err=unknown, fmt={}/{}/{}/{}, buf=0",
                            target_rate, target_bits, target_bits, channels
                        )
                    } else {
                        last_ex_err
                    };
                    return Err(msg);
                }

                let chosen_rate;
                let chosen_bits;
                let chosen_channels;
                let chosen_format;
                let is_exclusive;

                if exclusive_ok {
                    is_exclusive = true;
                    chosen_rate = target_rate;
                    chosen_bits = exclusive_bits;
                    chosen_channels = channels;
                    chosen_format = exclusive_format;
                } else {
                    is_exclusive = false;
                    // 2) Shared mode with AUTOCONVERTPCM + SRC_DEFAULT_QUALITY at the ORIGINAL rate.
                    let wf_shared = build_float_extensible(target_rate, channels);
                    let shared_flags = AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM
                        | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
                    let mut shared_autoconvert_ok = false;
                    let mut durations = vec![hns_preferred];
                    if hns_preferred != 200_000 {
                        durations.push(200_000);
                    }
                    for hns in durations {
                        if audio_client
                            .Initialize(
                                AUDCLNT_SHAREMODE_SHARED,
                                shared_flags,
                                hns,
                                0,
                                &wf_shared.Format,
                                None,
                            )
                            .is_ok()
                        {
                            shared_autoconvert_ok = true;
                            break;
                        }
                    }

                    if shared_autoconvert_ok {
                        chosen_rate = target_rate;
                        chosen_bits = 32;
                        chosen_channels = channels;
                        chosen_format = RenderFormat::Float32;
                    } else {
                        // 3) Last resort: device mix format + in-process Rust resampler fallback.
                        let mix_ptr = audio_client
                            .GetMixFormat()
                            .map_err(|e| format!("WASAPI GetMixFormat failed: {e}"))?;
                        // Copy the format header out before freeing the CoTaskMem allocation.
                        let mix = *mix_ptr;
                        let mut sub_format = GUID::zeroed();
                        let mut valid_bits = mix.wBitsPerSample;
                        if mix.wFormatTag == WAVE_FORMAT_EXTENSIBLE_TAG {
                            let ext_ptr = mix_ptr as *const WAVEFORMATEXTENSIBLE;
                            sub_format =
                                ptr::addr_of!((*ext_ptr).SubFormat).read_unaligned();
                            let vb = (*ext_ptr).Samples.wValidBitsPerSample;
                            if vb > 0 {
                                valid_bits = vb;
                            }
                        }

                        let init_res = audio_client.Initialize(
                            AUDCLNT_SHAREMODE_SHARED,
                            0,
                            hns_preferred.max(200_000),
                            0,
                            mix_ptr,
                            None,
                        );
                        CoTaskMemFree(Some(mix_ptr as *const _));
                        init_res
                            .map_err(|e| format!("WASAPI Shared Initialize failed: {e}"))?;

                        let is_float = mix.wFormatTag == WAVE_FORMAT_IEEE_FLOAT_TAG
                            || (mix.wFormatTag == WAVE_FORMAT_EXTENSIBLE_TAG
                                && sub_format == SUBTYPE_IEEE_FLOAT);
                        chosen_format = if is_float {
                            RenderFormat::Float32
                        } else if mix.wBitsPerSample == 16 {
                            RenderFormat::Pcm16
                        } else if mix.wBitsPerSample == 24 {
                            RenderFormat::Pcm24Packed
                        } else if valid_bits <= 24 {
                            RenderFormat::Pcm24In32
                        } else {
                            RenderFormat::Pcm32
                        };
                        chosen_rate = mix.nSamplesPerSec.max(8_000);
                        chosen_bits = match chosen_format {
                            RenderFormat::Pcm16 => 16,
                            RenderFormat::Pcm24Packed | RenderFormat::Pcm24In32 => 24,
                            RenderFormat::Pcm32 => 32,
                            RenderFormat::Float32 => 32,
                        };
                        chosen_channels = mix.nChannels.max(1);
                    }
                }

                let buffer_frame_count = audio_client
                    .GetBufferSize()
                    .map_err(|e| format!("WASAPI GetBufferSize failed: {e}"))?;

                let render_client: IAudioRenderClient = audio_client
                    .GetService()
                    .map_err(|e| format!("WASAPI GetService IAudioRenderClient failed: {e}"))?;

                audio_client
                    .Start()
                    .map_err(|e| format!("WASAPI Start failed: {e}"))?;

                let need_resampler = chosen_rate != target_rate;
                let resampler = if need_resampler {
                    Some(LinearResampler::new(
                        chosen_channels as usize,
                        target_rate,
                        chosen_rate,
                    ))
                } else {
                    None
                };
                eprintln!(
                    "src=PCM/{}/{}/{} align=F32 out={:?}/{}/{}/{}/{} mode={} gain=1.0",
                    requested_bit_depth,
                    requested_rate_hz,
                    requested_channels,
                    chosen_format,
                    chosen_bits,
                    chosen_bits,
                    chosen_rate,
                    buffer_frame_count,
                    if is_exclusive { "Exclusive" } else { "Shared" }
                );
                Ok(Self {
                    render_client,
                    audio_client,
                    buffer_frame_count,
                    channels: chosen_channels,
                    sample_rate_hz: chosen_rate,
                    bit_depth: chosen_bits,
                    render_format: chosen_format,
                    is_exclusive,
                    device_name: friendly_name,
                    is_usb_dac,
                    mm_task_handle,
                    staging: VecDeque::new(),
                    staging_capacity_frames: (buffer_frame_count as usize).max(1024) * 2,
                    resampler,
                    _com_guard: com_guard,
                })
            }
        }

        pub fn output_info(&self) -> OutputDeviceInfo {
            OutputDeviceInfo {
                device_name: if self.is_exclusive {
                    format!("{} (Exclusive)", self.device_name)
                } else {
                    format!("{} (Shared)", self.device_name)
                },
                is_exclusive_or_direct: self.is_exclusive,
                sample_rate_hz: self.sample_rate_hz,
                bit_depth: self.bit_depth,
                is_usb_dac: self.is_usb_dac,
                is_dop: false,
            }
        }

        pub fn supports_dop(&self) -> bool {
            self.is_exclusive
                && self.channels == 2
                && self.bit_depth >= 24
                && self.sample_rate_hz >= 176_400
                && matches!(
                    self.render_format,
                    RenderFormat::Pcm24In32 | RenderFormat::Pcm24Packed
                )
        }

        fn free_device_frames(&self) -> Result<usize, String> {
            let padding = unsafe {
                self.audio_client
                    .GetCurrentPadding()
                    .map_err(|e| format!("WASAPI GetCurrentPadding failed: {e}"))?
            };
            Ok(self
                .buffer_frame_count
                .saturating_sub(padding)
                .min(self.buffer_frame_count) as usize)
        }

        /// Frames still buffered inside the device/staging (expressed in source-rate frames).
        pub fn outstanding_frames(&self, src_rate: u32) -> f64 {
            let padding = unsafe { self.audio_client.GetCurrentPadding().unwrap_or(0) } as f64;
            let staging_frames = (self.staging.len() / self.channels.max(1) as usize) as f64;
            let dev_out = padding + staging_frames;
            dev_out * src_rate as f64 / self.sample_rate_hz.max(1) as f64
        }

        fn acquire_buffer(&self, frames: u32) -> Result<*mut u8, String> {
            match unsafe { self.render_client.GetBuffer(frames) } {
                Ok(ptr) => Ok(ptr),
                Err(e) if e.code() == AUDCLNT_E_BUFFER_TOO_LARGE => Ok(ptr::null_mut()),
                Err(e) if e.code() == AUDCLNT_E_DEVICE_INVALIDATED => {
                    Err("WASAPI device invalidated (unplugged or format changed)".to_string())
                }
                Err(e) => Err(format!("WASAPI GetBuffer failed: {e}")),
            }
        }

        fn release_buffer(&self, frames: u32) -> Result<(), String> {
            match unsafe { self.render_client.ReleaseBuffer(frames, 0) } {
                Ok(()) => Ok(()),
                Err(e) if e.code() == AUDCLNT_E_DEVICE_INVALIDATED => {
                    Err("WASAPI device invalidated (unplugged or format changed)".to_string())
                }
                Err(e) => Err(format!("WASAPI ReleaseBuffer failed: {e}")),
            }
        }

        fn clear_device_buffer(&mut self) {
            unsafe {
                let _ = self.audio_client.Stop();
                let _ = self.audio_client.Reset();
                let _ = self.audio_client.Start();
            }
            self.staging.clear();
            if let Some(r) = self.resampler.as_mut() {
                r.reset();
            }
        }

        /// Discards buffered audio (used on seek/pause transitions).
        pub fn flush(&mut self) {
            self.clear_device_buffer();
        }

        pub fn stop(&mut self) {
            unsafe {
                let _ = self.audio_client.Stop();
            }
            self.staging.clear();
            if let Some(r) = self.resampler.as_mut() {
                r.reset();
            }
        }

        /// Writes normalized interleaved `f32` frames at `src_rate`/`src_channels`.
        /// Returns how many input frames were accepted (may be less than `frames` when the
        /// device buffer is full; the caller must keep the remainder in its ring buffer).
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
            let src_ch = src_channels as usize;
            let dst_ch = self.channels as usize;

            // Fast path: 1:1 format and no pending staging/resampling -> write straight to WASAPI.
            let direct = self.resampler.is_none()
                && src_rate == self.sample_rate_hz
                && src_ch == dst_ch
                && self.staging.is_empty();
            if direct {
                let free = self.free_device_frames()?;
                let chunk = frames.min(free);
                if chunk == 0 {
                    return Ok(0);
                }
                let buf_ptr = self.acquire_buffer(chunk as u32)?;
                if buf_ptr.is_null() {
                    return Ok(0);
                }
                unsafe {
                    ptr::write_bytes(
                        buf_ptr,
                        0,
                        chunk * dst_ch * self.render_format.bytes_per_sample(),
                    );
                    write_f32_direct(
                        buf_ptr,
                        &samples[..chunk * src_ch],
                        dst_ch,
                        chunk,
                        self.render_format,
                    );
                }
                self.release_buffer(chunk as u32)?;
                return Ok(chunk);
            }

            // Conversion / resampling path: stage device-rate f32 frames, then drain into WASAPI.
            let mut consumed = 0usize;
            let mut frame_buf = vec![0.0f32; dst_ch];
            while consumed < frames {
                let staging_frames = self.staging.len() / dst_ch;
                if staging_frames >= self.staging_capacity_frames {
                    break;
                }
                let base = consumed * src_ch;
                for c in 0..dst_ch {
                    let sc = if c < src_ch { c } else { 0 };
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

            self.drain_staging()?;
            Ok(consumed)
        }

        fn drain_staging(&mut self) -> Result<(), String> {
            let dst_ch = self.channels as usize;
            while !self.staging.is_empty() {
                let free = self.free_device_frames()?;
                if free == 0 {
                    break;
                }
                let staged_frames = self.staging.len() / dst_ch;
                let chunk = staged_frames.min(free);
                if chunk == 0 {
                    break;
                }
                let buf_ptr = self.acquire_buffer(chunk as u32)?;
                if buf_ptr.is_null() {
                    break;
                }
                unsafe {
                    ptr::write_bytes(
                        buf_ptr,
                        0,
                        chunk * dst_ch * self.render_format.bytes_per_sample(),
                    );
                    write_f32_from_staging(
                        buf_ptr,
                        &mut self.staging,
                        dst_ch,
                        chunk,
                        self.render_format,
                    );
                }
                self.release_buffer(chunk as u32)?;
            }
            Ok(())
        }

        /// Writes native DoP v1.1 24-bit words (marker byte in bits 16..23) to an exclusive stream.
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
                return Err("DoP requires an exclusive 24-bit stereo stream".to_string());
            }
            let ch = channels as usize;
            let free = self.free_device_frames()?;
            let chunk = frames.min(free);
            if chunk == 0 {
                return Ok(0);
            }
            let buf_ptr = self.acquire_buffer(chunk as u32)?;
            if buf_ptr.is_null() {
                return Ok(0);
            }
            unsafe {
                let total = chunk * ch;
                ptr::write_bytes(
                    buf_ptr,
                    0,
                    total * self.render_format.bytes_per_sample(),
                );
                match self.render_format {
                    RenderFormat::Pcm24In32 => {
                        let out = slice::from_raw_parts_mut(buf_ptr as *mut i32, total);
                        for i in 0..total {
                            let w = words.get(i).copied().unwrap_or(0) & 0x00FF_FFFF;
                            out[i] = w << 8;
                        }
                    }
                    RenderFormat::Pcm24Packed => {
                        let out = slice::from_raw_parts_mut(buf_ptr, total * 3);
                        for i in 0..total {
                            let w = (words.get(i).copied().unwrap_or(0) & 0x00FF_FFFF) as u32;
                            out[i * 3] = (w & 0xFF) as u8;
                            out[i * 3 + 1] = ((w >> 8) & 0xFF) as u8;
                            out[i * 3 + 2] = ((w >> 16) & 0xFF) as u8;
                        }
                    }
                    _ => {
                        self.release_buffer(0)?;
                        return Err("Unsupported DoP render format".to_string());
                    }
                }
            }
            self.release_buffer(chunk as u32)?;
            Ok(chunk)
        }
    }

    impl Drop for WasapiOutput {
        fn drop(&mut self) {
            unsafe {
                let _ = self.audio_client.Stop();
            }
            if let Some(handle) = self.mm_task_handle.take() {
                unsafe {
                    let _ = AvRevertMmThreadCharacteristics(handle);
                }
            }
        }
    }

    fn buffer_duration_hns(preset: &str) -> i64 {
        match preset {
            "Low" => 1_000_000,    // 100 ms
            "High" => 4_000_000,   // 400 ms
            _ => 2_000_000,        // Medium 200 ms
        }
    }

    unsafe fn device_id_of(device: &IMMDevice) -> String {
        match device.GetId() {
            Ok(pw) => {
                let s = pw.to_string().unwrap_or_default();
                CoTaskMemFree(Some(pw.0 as *const _));
                s
            }
            Err(_) => String::new(),
        }
    }

    unsafe fn device_friendly_name(device: &IMMDevice) -> Option<String> {
        let store: IPropertyStore = device.OpenPropertyStore(STGM_READ).ok()?;
        let key = PKEY_Device_FriendlyName;
        let value = store.GetValue(&key).ok()?;
        let name = value.to_string();
        if name.trim().is_empty() {
            None
        } else {
            Some(name)
        }
    }

    /// Lists all active render (output) endpoints on Windows.
    pub fn list_output_devices() -> Vec<OutputDeviceDescriptor> {
        unsafe {
            let _com = ComGuard::init();
            let enumerator: IMMDeviceEnumerator =
                match CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL) {
                    Ok(e) => e,
                    Err(_) => return Vec::new(),
                };
            let default_id = enumerator
                .GetDefaultAudioEndpoint(eRender, eConsole)
                .map(|d| device_id_of(&d))
                .unwrap_or_default();
            let collection: IMMDeviceCollection =
                match enumerator.EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE) {
                    Ok(c) => c,
                    Err(_) => return Vec::new(),
                };
            let count = collection.GetCount().unwrap_or(0);
            let mut out = Vec::with_capacity(count as usize);
            for i in 0..count {
                let Ok(dev) = collection.Item(i) else {
                    continue;
                };
                let id = device_id_of(&dev);
                let name = device_friendly_name(&dev).unwrap_or_else(|| format!("Output {}", i + 1));
                let lower = name.to_ascii_lowercase();
                let is_usb_dac = lower.contains("usb")
                    || lower.contains("dac")
                    || lower.contains("external");
                out.push(OutputDeviceDescriptor {
                    id: id.clone(),
                    name,
                    is_default: id == default_id,
                    is_usb_dac,
                    is_exclusive_capable: true,
                });
            }
            out
        }
    }

    fn build_pcm_extensible_container(
        sample_rate: u32,
        channels: u16,
        valid_bits: u16,
        container_bits: u16,
    ) -> WAVEFORMATEXTENSIBLE {
        let block_align = channels * (container_bits / 8);
        let avg_bytes = sample_rate * block_align as u32;
        let channel_mask = match channels {
            1 => 0x4,
            _ => 0x3,
        };

        WAVEFORMATEXTENSIBLE {
            Format: WAVEFORMATEX {
                wFormatTag: WAVE_FORMAT_EXTENSIBLE_TAG,
                nChannels: channels,
                nSamplesPerSec: sample_rate,
                nAvgBytesPerSec: avg_bytes,
                nBlockAlign: block_align,
                wBitsPerSample: container_bits,
                cbSize: (std::mem::size_of::<WAVEFORMATEXTENSIBLE>()
                    - std::mem::size_of::<WAVEFORMATEX>()) as u16,
            },
            Samples: WAVEFORMATEXTENSIBLE_0 {
                wValidBitsPerSample: valid_bits,
            },
            dwChannelMask: channel_mask,
            SubFormat: SUBTYPE_PCM,
        }
    }

    fn build_float_extensible(sample_rate: u32, channels: u16) -> WAVEFORMATEXTENSIBLE {
        let block_align = channels * 4;
        let avg_bytes = sample_rate * block_align as u32;
        let channel_mask = match channels {
            1 => 0x4,
            _ => 0x3,
        };

        WAVEFORMATEXTENSIBLE {
            Format: WAVEFORMATEX {
                wFormatTag: WAVE_FORMAT_EXTENSIBLE_TAG,
                nChannels: channels,
                nSamplesPerSec: sample_rate,
                nAvgBytesPerSec: avg_bytes,
                nBlockAlign: block_align,
                wBitsPerSample: 32,
                cbSize: (std::mem::size_of::<WAVEFORMATEXTENSIBLE>()
                    - std::mem::size_of::<WAVEFORMATEX>()) as u16,
            },
            Samples: WAVEFORMATEXTENSIBLE_0 {
                wValidBitsPerSample: 32,
            },
            dwChannelMask: channel_mask,
            SubFormat: SUBTYPE_IEEE_FLOAT,
        }
    }

    #[inline]
    unsafe fn write_one_sample(dst: *mut u8, sample_index: usize, v: f32, format: RenderFormat) {
        let v = v.clamp(-1.0, 1.0);
        match format {
            RenderFormat::Pcm16 => {
                let out = dst as *mut i16;
                out.add(sample_index)
                    .write_unaligned((v * 32_767.0).round() as i16);
            }
            RenderFormat::Pcm24Packed => {
                let q = (v * 8_388_607.0).round() as i32;
                let b = q.to_le_bytes();
                let o = dst.add(sample_index * 3);
                o.write(b[0]);
                o.add(1).write(b[1]);
                o.add(2).write(b[2]);
            }
            RenderFormat::Pcm24In32 => {
                let q = (v * 8_388_607.0).round() as i32;
                let out = dst as *mut i32;
                out.add(sample_index).write_unaligned(q << 8);
            }
            RenderFormat::Pcm32 => {
                let q = (v as f64 * 2_147_483_647.0).round() as i32;
                let out = dst as *mut i32;
                out.add(sample_index).write_unaligned(q);
            }
            RenderFormat::Float32 => {
                let out = dst as *mut f32;
                out.add(sample_index).write_unaligned(v);
            }
        }
    }

    unsafe fn write_f32_direct(
        dst: *mut u8,
        samples: &[f32],
        dst_ch: usize,
        frames: usize,
        format: RenderFormat,
    ) {
        let total = frames * dst_ch;
        for i in 0..total {
            write_one_sample(dst, i, samples.get(i).copied().unwrap_or(0.0), format);
        }
    }

    unsafe fn write_f32_from_staging(
        dst: *mut u8,
        staging: &mut VecDeque<f32>,
        dst_ch: usize,
        frames: usize,
        format: RenderFormat,
    ) {
        let total = frames * dst_ch;
        for i in 0..total {
            let v = staging.pop_front().unwrap_or(0.0);
            write_one_sample(dst, i, v, format);
        }
    }

}

#[cfg(windows)]
pub use imp::{list_output_devices, WasapiOutput};

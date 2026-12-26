//! Windows WASAPI Exclusive Mode output with automatic hardware sample-rate switching.

#[cfg(windows)]
mod imp {
    use crate::decoder::{PcmBuffer, PcmFrame};
    use crate::OutputDeviceInfo;
    use std::ptr;
    use std::slice;
    use std::thread;
    use std::time::Duration;
    use windows::core::GUID;
    use windows::Win32::Media::Audio::{
        eConsole, eRender, IAudioClient, IAudioRenderClient, IMMDeviceEnumerator,
        MMDeviceEnumerator, AUDCLNT_SHAREMODE_EXCLUSIVE, AUDCLNT_SHAREMODE_SHARED,
        WAVEFORMATEX, WAVEFORMATEXTENSIBLE, WAVEFORMATEXTENSIBLE_0,
    };
    use windows::Win32::System::Com::{
        CoCreateInstance, CoInitializeEx, CoTaskMemFree, CoUninitialize, CLSCTX_ALL,
        COINIT_MULTITHREADED,
    };

    const WAVE_FORMAT_EXTENSIBLE_TAG: u16 = 0xFFFE;
    const SUBTYPE_PCM: GUID = GUID::from_u128(0x00000001_0000_0010_8000_00aa00389b71);
    const SUBTYPE_IEEE_FLOAT: GUID = GUID::from_u128(0x00000003_0000_0010_8000_00aa00389b71);

    #[derive(Clone, Copy, PartialEq, Eq)]
    enum RenderFormat {
        Pcm16,
        Pcm24In32,
        Pcm32,
        Float32,
    }

    struct ComGuard {
        should_uninit: bool,
    }

    impl ComGuard {
        unsafe fn init() -> Self {
            let hr = CoInitializeEx(None, COINIT_MULTITHREADED);
            // S_OK (0) or S_FALSE (1) means this thread owns a COM init refcount.
            // RPC_E_CHANGED_MODE means COM is already initialized on this thread.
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

    pub struct WasapiOutput {
        render_client: IAudioRenderClient,
        audio_client: IAudioClient,
        buffer_frame_count: u32,
        channels: u16,
        sample_rate_hz: u32,
        bit_depth: u32,
        render_format: RenderFormat,
        is_exclusive: bool,
        // Dropped last so CoUninitialize() runs after all COM interfaces are released.
        _com_guard: ComGuard,
    }

    impl WasapiOutput {
        pub fn open(
            requested_rate_hz: u32,
            requested_channels: u16,
            requested_bit_depth: u32,
        ) -> Result<Self, String> {
            unsafe {
                let com_guard = ComGuard::init();

                let enumerator: IMMDeviceEnumerator =
                    CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
                        .map_err(|e| format!("WASAPI MMDeviceEnumerator failed: {e}"))?;

                let device = enumerator
                    .GetDefaultAudioEndpoint(eRender, eConsole)
                    .map_err(|e| format!("WASAPI GetDefaultAudioEndpoint failed: {e}"))?;

                let audio_client: IAudioClient = device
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

                // Try WASAPI Exclusive Mode with 1:1 source sample rate first.
                let wf_exclusive = build_pcm_extensible(target_rate, channels, target_bits);
                let hns_duration: i64 = 500_000; // 50ms in 100-ns units

                let exclusive_supported = audio_client
                    .IsFormatSupported(AUDCLNT_SHAREMODE_EXCLUSIVE, &wf_exclusive.Format, None)
                    .is_ok();

                let (is_exclusive, sample_rate_hz, bit_depth, out_channels, render_format) =
                    if exclusive_supported
                        && audio_client
                            .Initialize(
                                AUDCLNT_SHAREMODE_EXCLUSIVE,
                                0,
                                hns_duration,
                                hns_duration,
                                &wf_exclusive.Format,
                                None,
                            )
                            .is_ok()
                    {
                        let rf = match target_bits {
                            16 => RenderFormat::Pcm16,
                            24 => RenderFormat::Pcm24In32,
                            _ => RenderFormat::Pcm32,
                        };
                        (true, target_rate, target_bits as u32, channels, rf)
                    } else {
                        // Graceful fallback to WASAPI Shared Mode.
                        let mix_ptr = audio_client
                            .GetMixFormat()
                            .map_err(|e| format!("WASAPI GetMixFormat failed: {e}"))?;
                        let mix = *mix_ptr;
                        let is_ext_float = if mix.wFormatTag == WAVE_FORMAT_EXTENSIBLE_TAG {
                            let ext_ptr = mix_ptr as *const WAVEFORMATEXTENSIBLE;
                            let sub_format = ptr::addr_of!((*ext_ptr).SubFormat).read_unaligned();
                            sub_format == SUBTYPE_IEEE_FLOAT
                        } else {
                            false
                        };

                        let init_res = audio_client.Initialize(
                            AUDCLNT_SHAREMODE_SHARED,
                            0,
                            hns_duration,
                            0,
                            mix_ptr,
                            None,
                        );
                        CoTaskMemFree(Some(mix_ptr as *const _));
                        init_res.map_err(|e| format!("WASAPI Shared Initialize failed: {e}"))?;

                        let rf = if is_ext_float {
                            RenderFormat::Float32
                        } else if mix.wBitsPerSample == 16 {
                            RenderFormat::Pcm16
                        } else if mix.wFormatTag == WAVE_FORMAT_EXTENSIBLE_TAG {
                            RenderFormat::Pcm32
                        } else {
                            RenderFormat::Float32
                        };

                        (
                            false,
                            mix.nSamplesPerSec,
                            mix.wBitsPerSample as u32,
                            mix.nChannels,
                            rf,
                        )
                    };

                let buffer_frame_count = audio_client
                    .GetBufferSize()
                    .map_err(|e| format!("WASAPI GetBufferSize failed: {e}"))?;

                let render_client: IAudioRenderClient = audio_client
                    .GetService()
                    .map_err(|e| format!("WASAPI GetService IAudioRenderClient failed: {e}"))?;

                audio_client
                    .Start()
                    .map_err(|e| format!("WASAPI Start failed: {e}"))?;

                Ok(Self {
                    render_client,
                    audio_client,
                    buffer_frame_count,
                    channels: out_channels,
                    sample_rate_hz,
                    bit_depth,
                    render_format,
                    is_exclusive,
                    _com_guard: com_guard,
                })
            }
        }

        pub fn output_info(&self) -> OutputDeviceInfo {
            OutputDeviceInfo {
                device_name: if self.is_exclusive {
                    "WASAPI Exclusive".to_string()
                } else {
                    "WASAPI Shared".to_string()
                },
                is_exclusive_or_direct: self.is_exclusive,
                sample_rate_hz: self.sample_rate_hz,
                bit_depth: self.bit_depth,
                is_usb_dac: false,
            }
        }

        pub fn write_pcm(&mut self, frame: &PcmFrame) -> Result<(), String> {
            if frame.frames == 0 {
                return Ok(());
            }

            let src_ch = frame.channels as usize;
            let dst_ch = self.channels as usize;
            let mut offset_frames = 0usize;

            while offset_frames < frame.frames {
                let padding = unsafe {
                    self.audio_client
                        .GetCurrentPadding()
                        .map_err(|e| format!("WASAPI GetCurrentPadding failed: {e}"))?
                };
                let available = self.buffer_frame_count.saturating_sub(padding) as usize;
                if available == 0 {
                    thread::sleep(Duration::from_millis(2));
                    continue;
                }

                let chunk_frames = (frame.frames - offset_frames).min(available);
                unsafe {
                    let buf_ptr = self
                        .render_client
                        .GetBuffer(chunk_frames as u32)
                        .map_err(|e| format!("WASAPI GetBuffer failed: {e}"))?;

                    write_converted_samples(
                        buf_ptr,
                        &frame.buffer,
                        offset_frames,
                        chunk_frames,
                        src_ch,
                        dst_ch,
                        self.render_format,
                    );

                    self.render_client
                        .ReleaseBuffer(chunk_frames as u32, 0)
                        .map_err(|e| format!("WASAPI ReleaseBuffer failed: {e}"))?;
                }
                offset_frames += chunk_frames;
            }
            Ok(())
        }
    }

    impl Drop for WasapiOutput {
        fn drop(&mut self) {
            unsafe {
                let _ = self.audio_client.Stop();
            }
        }
    }

    fn build_pcm_extensible(sample_rate: u32, channels: u16, bits: u16) -> WAVEFORMATEXTENSIBLE {
        let container_bits = if bits == 24 { 32 } else { bits };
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
                wValidBitsPerSample: bits,
            },
            dwChannelMask: channel_mask,
            SubFormat: SUBTYPE_PCM,
        }
    }

    unsafe fn write_converted_samples(
        dst_ptr: *mut u8,
        src: &PcmBuffer,
        start_frame: usize,
        frame_count: usize,
        src_ch: usize,
        dst_ch: usize,
        format: RenderFormat,
    ) {
        let total_dst = frame_count * dst_ch;
        match format {
            RenderFormat::Pcm16 => {
                let out = slice::from_raw_parts_mut(dst_ptr as *mut i16, total_dst);
                for f in 0..frame_count {
                    let sf = start_frame + f;
                    for c in 0..dst_ch {
                        let sc = c.min(src_ch - 1);
                        let idx = sf * src_ch + sc;
                        out[f * dst_ch + c] = match src {
                            PcmBuffer::S16(v) => v[idx],
                            PcmBuffer::S24(v) => (v[idx] >> 8) as i16,
                            PcmBuffer::S32(v) => (v[idx] >> 16) as i16,
                            PcmBuffer::F32(v) => {
                                (v[idx].clamp(-1.0, 1.0) * 32_767.0).round() as i16
                            }
                        };
                    }
                }
            }
            RenderFormat::Pcm24In32 | RenderFormat::Pcm32 => {
                let out = slice::from_raw_parts_mut(dst_ptr as *mut i32, total_dst);
                for f in 0..frame_count {
                    let sf = start_frame + f;
                    for c in 0..dst_ch {
                        let sc = c.min(src_ch - 1);
                        let idx = sf * src_ch + sc;
                        out[f * dst_ch + c] = match src {
                            PcmBuffer::S16(v) => (v[idx] as i32) << 16,
                            PcmBuffer::S24(v) => v[idx] << 8,
                            PcmBuffer::S32(v) => v[idx],
                            PcmBuffer::F32(v) => {
                                (v[idx].clamp(-1.0, 1.0) * 2_147_483_647.0).round() as i32
                            }
                        };
                    }
                }
            }
            RenderFormat::Float32 => {
                let out = slice::from_raw_parts_mut(dst_ptr as *mut f32, total_dst);
                for f in 0..frame_count {
                    let sf = start_frame + f;
                    for c in 0..dst_ch {
                        let sc = c.min(src_ch - 1);
                        let idx = sf * src_ch + sc;
                        out[f * dst_ch + c] = match src {
                            PcmBuffer::S16(v) => v[idx] as f32 / 32_768.0,
                            PcmBuffer::S24(v) => v[idx] as f32 / 8_388_608.0,
                            PcmBuffer::S32(v) => v[idx] as f32 / 2_147_483_648.0,
                            PcmBuffer::F32(v) => v[idx],
                        };
                    }
                }
            }
        }
        let _ = ptr::NonNull::new(dst_ptr);
    }
}

#[cfg(windows)]
pub use imp::WasapiOutput;

use std::cell::RefCell;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::slice;

use dolby_vision::rpu::ConversionMode;
use dolby_vision::rpu::dovi_rpu::DoviRpu;
use dolby_vision::rpu::rpu_data_nlq::DoviELType;
use jni_sys::{JNIEnv, jboolean, jclass, jint, jintArray, jobject};

const NAL_UNIT_TYPE_RPU: u8 = 62;
const NAL_UNIT_TYPE_ENHANCEMENT_LAYER: u8 = 63;

const EL_TYPE_UNKNOWN: i32 = 0;
const EL_TYPE_MEL: i32 = 1;
const EL_TYPE_FEL: i32 = 2;

const ERR_INVALID_ARGS: i32 = -1;
const ERR_CONVERT_FAILED: i32 = -2;
const ERR_FEL_REJECTED: i32 = -3;
const ERR_OVERFLOW: i32 = -4;
const ERR_EL_UNKNOWN_REJECTED: i32 = -5;

const STATS_LEN: usize = 5;

#[derive(Default, Debug, Clone, Copy, PartialEq, Eq)]
struct ConvertStats {
    profile: i32,
    el_type: i32,
    rpu_converted: i32,
    el_stripped: i32,
    rpu_refused: i32,
}

thread_local! {
    static SCRATCH: RefCell<Vec<u8>> = RefCell::new(Vec::new());
}

#[inline]
fn nal_unit_type(header_byte: u8) -> u8 {
    (header_byte >> 1) & 0x3F
}

#[inline]
fn start_code_len(data: &[u8], at: usize) -> Option<usize> {
    let rest = data.get(at..)?;
    if rest.len() >= 3 && rest[0] == 0 && rest[1] == 0 && rest[2] == 1 {
        Some(3)
    } else if rest.len() >= 4 && rest[0] == 0 && rest[1] == 0 && rest[2] == 0 && rest[3] == 1 {
        Some(4)
    } else {
        None
    }
}

/// Finds the start index of the next Annex B start code at or after `from`, or `data.len()`.
fn next_start_code(data: &[u8], from: usize) -> usize {
    let limit = data.len();
    let mut i = from;
    while i + 2 < limit {
        if data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1 {
            return if i > from && data[i - 1] == 0 { i - 1 } else { i };
        }
        i += 1;
    }
    limit
}

fn contains_dovi_nalu(data: &[u8]) -> bool {
    let mut unit = 0;
    while unit < data.len() {
        let Some(sc_len) = start_code_len(data, unit) else {
            return false;
        };
        let payload = unit + sc_len;
        if payload >= data.len() {
            return false;
        }
        let nalu_type = nal_unit_type(data[payload]);
        if nalu_type == NAL_UNIT_TYPE_RPU || nalu_type == NAL_UNIT_TYPE_ENHANCEMENT_LAYER {
            return true;
        }
        unit = next_start_code(data, payload);
    }
    false
}

/// Converts a single Annex B HEVC access unit in-place inside `buf[..size]`, with total writable
/// space `buf.len()`. Drops NAL type 63 (EL) and converts Profile 7 NAL type 62 (RPU) to Profile
/// 8.1 via `dolby_vision::rpu::ConversionMode::To81`.
///
/// On any error (parse failure, FEL rejection when `!allow_fel`, or capacity overflow), `buf` is
/// left untouched and a negative error code is returned.
fn convert_access_unit(
    buf: &mut [u8],
    size: usize,
    allow_fel: bool,
    mel_confirmed: bool,
) -> Result<(usize, ConvertStats), (i32, ConvertStats)> {
    convert_access_unit_with_limit(buf, size, buf.len(), allow_fel, mel_confirmed)
}

// Catches internal panics (such as malformed metadata triggering a panic in the Dolby Vision crate)
// and reports them through the same ERR_CONVERT_FAILED path as any other conversion failure.
fn catch_convert<F>(work: F) -> Result<(usize, ConvertStats), (i32, ConvertStats)>
where
    F: FnOnce() -> Result<(usize, ConvertStats), (i32, ConvertStats)>,
{
    catch_unwind(AssertUnwindSafe(work)).unwrap_or_else(|_| {
        Err((
            ERR_CONVERT_FAILED,
            ConvertStats {
                rpu_refused: 1,
                ..ConvertStats::default()
            },
        ))
    })
}

fn convert_access_unit_with_limit(
    buf: &mut [u8],
    size: usize,
    capacity_limit: usize,
    allow_fel: bool,
    mel_confirmed: bool,
) -> Result<(usize, ConvertStats), (i32, ConvertStats)> {
    catch_convert(|| convert_access_unit_inner(buf, size, capacity_limit, allow_fel, mel_confirmed))
}

fn convert_access_unit_inner(
    buf: &mut [u8],
    size: usize,
    capacity_limit: usize,
    allow_fel: bool,
    mel_confirmed: bool,
) -> Result<(usize, ConvertStats), (i32, ConvertStats)> {
    let mut stats = ConvertStats::default();
    if size == 0 || size > buf.len() {
        return Err((ERR_INVALID_ARGS, stats));
    }

    if start_code_len(&buf[..size], 0).is_none() || !contains_dovi_nalu(&buf[..size]) {
        return Ok((size, stats));
    }

    let mut session_mel_confirmed = mel_confirmed;

    let result = SCRATCH.with(|cell| {
        let mut out = cell.borrow_mut();
        out.clear();
        let cap = out.capacity();
        if cap < size {
            out.reserve(size - cap);
        }

        let input = &buf[..size];
        let mut unit = 0;
        while unit < size {
            let Some(sc_len) = start_code_len(input, unit) else {
                out.extend_from_slice(&input[unit..size]);
                break;
            };
            let payload = unit + sc_len;
            if payload >= size {
                out.extend_from_slice(&input[unit..size]);
                break;
            }
            let next = next_start_code(input, payload);
            let nalu_type = nal_unit_type(input[payload]);

            match nalu_type {
                NAL_UNIT_TYPE_ENHANCEMENT_LAYER => {
                    stats.el_stripped += 1;
                }
                NAL_UNIT_TYPE_RPU => {
                    let nalu = &input[payload..next];
                    let mut rpu = match DoviRpu::parse_unspec62_nalu(nalu) {
                        Ok(parsed) => parsed,
                        Err(_) => {
                            stats.rpu_refused += 1;
                            return Err((ERR_CONVERT_FAILED, stats));
                        }
                    };

                    stats.profile = rpu.dovi_profile as i32;
                    stats.el_type = match rpu.el_type {
                        Some(DoviELType::MEL) => {
                            session_mel_confirmed = true;
                            EL_TYPE_MEL
                        }
                        Some(DoviELType::FEL) => EL_TYPE_FEL,
                        None => {
                            if rpu.dovi_profile == 7 && rpu.header.use_prev_vdr_rpu_flag && session_mel_confirmed {
                                EL_TYPE_MEL
                            } else {
                                EL_TYPE_UNKNOWN
                            }
                        }
                    };

                    if rpu.dovi_profile == 7 {
                        if !allow_fel {
                            if stats.el_type == EL_TYPE_FEL {
                                stats.rpu_refused += 1;
                                return Err((ERR_FEL_REJECTED, stats));
                            }
                            if stats.el_type != EL_TYPE_MEL {
                                stats.rpu_refused += 1;
                                return Err((ERR_EL_UNKNOWN_REJECTED, stats));
                            }
                        }
                        if rpu.convert_with_mode(ConversionMode::To81).is_err() {
                            stats.rpu_refused += 1;
                            return Err((ERR_CONVERT_FAILED, stats));
                        }
                        let converted = match rpu.write_hevc_unspec62_nalu() {
                            Ok(bytes) => bytes,
                            Err(_) => {
                                stats.rpu_refused += 1;
                                return Err((ERR_CONVERT_FAILED, stats));
                            }
                        };
                        out.extend_from_slice(&input[unit..payload]);
                        out.extend_from_slice(&converted);
                        stats.rpu_converted += 1;
                    } else {
                        out.extend_from_slice(&input[unit..next]);
                    }
                }
                _ => {
                    out.extend_from_slice(&input[unit..next]);
                }
            }

            unit = next;
        }

        let max_len = capacity_limit.min(buf.len());
        if out.len() > max_len {
            stats.rpu_refused += 1;
            return Err((ERR_OVERFLOW, stats));
        }

        let new_size = out.len();
        buf[..new_size].copy_from_slice(&out[..new_size]);
        Ok((new_size, stats))
    });

    result
}

unsafe fn write_stats(env: *mut JNIEnv, stats_out: jintArray, stats: ConvertStats) {
    if env.is_null() || stats_out.is_null() {
        return;
    }
    let funcs = unsafe { *env };
    if funcs.is_null() {
        return;
    }
    let len = unsafe { ((*funcs).v1_1.GetArrayLength)(env, stats_out) };
    if len >= STATS_LEN as jint {
        let values: [jint; STATS_LEN] = [
            stats.profile,
            stats.el_type,
            stats.rpu_converted,
            stats.el_stripped,
            stats.rpu_refused,
        ];
        unsafe { ((*funcs).v1_1.SetIntArrayRegion)(env, stats_out, 0, STATS_LEN as jint, values.as_ptr()) };
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn Java_dev_octave_player_DolbyVisionRpuNative_nativeConvertAccessUnit(
    env: *mut JNIEnv,
    _class: jclass,
    buffer: jobject,
    offset: jint,
    size: jint,
    capacity: jint,
    allow_fel: jboolean,
    mel_confirmed: jboolean,
    stats_out: jintArray,
) -> jint {
    catch_unwind(AssertUnwindSafe(|| {
        if env.is_null() || buffer.is_null() || offset < 0 || size <= 0 || capacity < offset + size {
            return ERR_INVALID_ARGS;
        }

        let funcs = unsafe { *env };
        if funcs.is_null() {
            return ERR_INVALID_ARGS;
        }
        let base_ptr = unsafe { ((*funcs).v1_4.GetDirectBufferAddress)(env, buffer) } as *mut u8;
        let direct_cap = unsafe { ((*funcs).v1_4.GetDirectBufferCapacity)(env, buffer) };
        if base_ptr.is_null() || direct_cap < (offset as i64 + size as i64) {
            return ERR_INVALID_ARGS;
        }

        let effective_cap = (capacity as i64).min(direct_cap) as usize;
        let offset_usize = offset as usize;
        let size_usize = size as usize;
        let writable_len = effective_cap - offset_usize;

        let slice = unsafe { slice::from_raw_parts_mut(base_ptr.add(offset_usize), writable_len) };
        match convert_access_unit(slice, size_usize, allow_fel, mel_confirmed) {
            Ok((new_size, stats)) => {
                unsafe { write_stats(env, stats_out, stats) };
                new_size as jint
            }
            Err((code, stats)) => {
                unsafe { write_stats(env, stats_out, stats) };
                code
            }
        }
    }))
    .unwrap_or(ERR_CONVERT_FAILED)
}

#[cfg(test)]
mod tests {
    use super::*;
    use dolby_vision::rpu::generate::{GenerateConfig, VideoShot};

    fn make_profile7_mel_rpu() -> DoviRpu {
        let mut rpus = GenerateConfig {
            length: 1,
            shots: vec![VideoShot {
                start: 0,
                duration: 1,
                ..Default::default()
            }],
            ..Default::default()
        }
        .generate_rpu_list()
        .expect("generate valid base RPU");
        let mut rpu = rpus.remove(0);
        rpu.convert_with_mode(ConversionMode::ToMel)
            .expect("convert generated RPU to Profile 7 MEL");
        rpu
    }

    fn make_profile7_mel_nalu() -> Vec<u8> {
        let rpu = make_profile7_mel_rpu();
        let bytes = rpu.write_hevc_unspec62_nalu().expect("serialize MEL NALU");
        let reparsed = DoviRpu::parse_unspec62_nalu(&bytes).expect("reparse MEL NALU");
        assert_eq!(reparsed.dovi_profile, 7);
        assert_eq!(reparsed.el_type, Some(DoviELType::MEL));
        bytes
    }

    fn make_profile7_fel_nalu() -> Vec<u8> {
        let mut rpu = make_profile7_mel_rpu();
        let mapping = rpu.rpu_data_mapping.as_mut().expect("Profile 7 has mapping data");
        let nlq = mapping.nlq.as_mut().expect("Profile 7 has NLQ data");
        nlq.nlq_offset = [512; 3];
        nlq.vdr_in_max_int = [0; 3];
        nlq.vdr_in_max = [1_048_576; 3];
        nlq.linear_deadzone_slope = [2_048; 3];
        rpu.modified = true;
        let bytes = rpu.write_hevc_unspec62_nalu().expect("serialize FEL NALU");
        let reparsed = DoviRpu::parse_unspec62_nalu(&bytes).expect("reparse FEL NALU");
        assert_eq!(reparsed.dovi_profile, 7);
        assert_eq!(reparsed.el_type, Some(DoviELType::FEL));
        bytes
    }

    fn make_profile7_unknown_el_nalu() -> Vec<u8> {
        let mut rpu = make_profile7_mel_rpu();
        rpu.header.use_prev_vdr_rpu_flag = true;
        rpu.rpu_data_mapping = None;
        rpu.el_type = None;
        rpu.modified = true;
        let bytes = rpu.write_hevc_unspec62_nalu().expect("serialize unknown-EL NALU");
        let reparsed = DoviRpu::parse_unspec62_nalu(&bytes).expect("reparse unknown-EL NALU");
        assert_eq!(reparsed.dovi_profile, 7);
        assert_eq!(reparsed.el_type, None);
        bytes
    }

    fn extract_nalus(data: &[u8]) -> Vec<(u8, Vec<u8>)> {
        let mut units = Vec::new();
        let mut unit = 0;
        while unit < data.len() {
            let sc = start_code_len(data, unit).expect("valid start code");
            let payload = unit + sc;
            let next = next_start_code(data, payload);
            units.push((nal_unit_type(data[payload]), data[payload..next].to_vec()));
            unit = next;
        }
        units
    }

    fn build_access_unit(nalus: &[&[u8]]) -> Vec<u8> {
        let mut out = Vec::new();
        for nalu in nalus {
            out.extend_from_slice(&[0x00, 0x00, 0x00, 0x01]);
            out.extend_from_slice(nalu);
        }
        out
    }

    #[test]
    fn non_dovi_access_unit_is_untouched() {
        // VPS (32) + IDR (19) Annex B units
        let mut buf = vec![
            0x00, 0x00, 0x00, 0x01, 0x40, 0x01, 0xAA, 0xBB,
            0x00, 0x00, 0x00, 0x01, 0x26, 0x01, 0xCC, 0xDD,
        ];
        let original = buf.clone();
        let len = buf.len();
        let (new_len, stats) = convert_access_unit(&mut buf, len, false, false).unwrap();
        assert_eq!(new_len, len);
        assert_eq!(buf, original);
        assert_eq!(stats, ConvertStats::default());
    }

    #[test]
    fn strips_enhancement_layer_nal_type_63() {
        // IDR (19) + EL (63 -> 0x7E 0x01)
        let mut buf = vec![
            0x00, 0x00, 0x00, 0x01, 0x26, 0x01, 0x11, 0x22,
            0x00, 0x00, 0x00, 0x01, 0x7E, 0x01, 0x99, 0x88, 0x77,
        ];
        let len = buf.len();
        let (new_len, stats) = convert_access_unit(&mut buf, len, false, false).unwrap();
        assert_eq!(new_len, 8);
        assert_eq!(&buf[..new_len], &[0x00, 0x00, 0x00, 0x01, 0x26, 0x01, 0x11, 0x22]);
        assert_eq!(stats.el_stripped, 1);
        assert_eq!(stats.rpu_converted, 0);
    }

    #[test]
    fn malformed_rpu_leaves_buffer_untouched() {
        // IDR (19) + malformed RPU (62 -> 0x7C 0x01)
        let mut buf = vec![
            0x00, 0x00, 0x00, 0x01, 0x26, 0x01, 0x11, 0x22,
            0x00, 0x00, 0x00, 0x01, 0x7C, 0x01, 0xFF, 0xEE,
        ];
        let original = buf.clone();
        let len = buf.len();
        let err = convert_access_unit(&mut buf, len, false, false).unwrap_err();
        assert_eq!(err.0, ERR_CONVERT_FAILED);
        assert_eq!(err.1.rpu_refused, 1);
        assert_eq!(buf, original);
    }

    #[test]
    fn mel_profile7_converts_to_profile81_strips_el_and_preserves_base_layer() {
        let vps: &[u8] = &[0x40, 0x01, 0x0C, 0x01, 0xFF, 0xFF];
        let idr: &[u8] = &[0x26, 0x01, 0xAF, 0x11, 0x22, 0x33, 0x44];
        let el: &[u8] = &[0x7E, 0x01, 0xDE, 0xAD, 0xBE, 0xEF];
        let mel_rpu = make_profile7_mel_nalu();

        let mut buf = build_access_unit(&[vps, idr, el, &mel_rpu]);
        let input_len = buf.len();
        buf.resize(input_len + 64, 0);

        let (new_len, stats) = convert_access_unit(&mut buf, input_len, false, false).unwrap();
        assert_eq!(stats.profile, 7);
        assert_eq!(stats.el_type, EL_TYPE_MEL);
        assert_eq!(stats.rpu_converted, 1);
        assert_eq!(stats.el_stripped, 1);
        assert_eq!(stats.rpu_refused, 0);

        let units = extract_nalus(&buf[..new_len]);
        assert_eq!(units.len(), 3);
        assert_eq!(units[0], (32, vps.to_vec()));
        assert_eq!(units[1], (19, idr.to_vec()));
        assert_eq!(units[2].0, NAL_UNIT_TYPE_RPU);
        assert!(units.iter().all(|(ty, _)| *ty != NAL_UNIT_TYPE_ENHANCEMENT_LAYER));

        let converted_rpu = DoviRpu::parse_unspec62_nalu(&units[2].1).expect("parse converted 8.1 RPU");
        assert_eq!(converted_rpu.dovi_profile, 8);
        assert_eq!(converted_rpu.el_type, None);
        assert!(converted_rpu.header.disable_residual_flag);
    }

    #[test]
    fn mel_followed_by_use_prev_rpu_inherits_mel_and_converts_to_profile81() {
        let idr: &[u8] = &[0x26, 0x01, 0x01, 0x02, 0x03];
        let p_slice: &[u8] = &[0x02, 0x01, 0x04, 0x05, 0x06];
        let el: &[u8] = &[0x7E, 0x01, 0xFE, 0xDC];
        let mel_rpu = make_profile7_mel_nalu();
        let prev_rpu = make_profile7_unknown_el_nalu();

        // Frame 1 confirms MEL.
        let mut frame1 = build_access_unit(&[idr, el, &mel_rpu]);
        let len1 = frame1.len();
        frame1.resize(len1 + 64, 0);
        let (_, stats1) = convert_access_unit(&mut frame1, len1, false, false).unwrap();
        assert_eq!(stats1.el_type, EL_TYPE_MEL);

        // Frame 2 uses `use_prev_vdr_rpu_flag = true` with `mel_confirmed = true` from Frame 1.
        let mut frame2 = build_access_unit(&[p_slice, el, &prev_rpu]);
        let len2 = frame2.len();
        frame2.resize(len2 + 64, 0);
        let (new_len2, stats2) = convert_access_unit(&mut frame2, len2, false, true).unwrap();
        assert_eq!(stats2.profile, 7);
        assert_eq!(stats2.el_type, EL_TYPE_MEL);
        assert_eq!(stats2.rpu_converted, 1);
        assert_eq!(stats2.el_stripped, 1);
        assert_eq!(stats2.rpu_refused, 0);

        let units = extract_nalus(&frame2[..new_len2]);
        assert_eq!(units.len(), 2);
        assert_eq!(units[0], (1, p_slice.to_vec()));
        assert_eq!(units[1].0, NAL_UNIT_TYPE_RPU);
        let converted = DoviRpu::parse_unspec62_nalu(&units[1].1).expect("parse converted use_prev RPU");
        assert_eq!(converted.dovi_profile, 8);
        assert!(converted.header.use_prev_vdr_rpu_flag);
        assert!(converted.header.disable_residual_flag);
        assert!(!converted.header.el_spatial_resampling_filter_flag);
    }

    #[test]
    fn fel_profile7_rejected_in_mel_only_mode_leaving_buffer_untouched() {
        let idr: &[u8] = &[0x26, 0x01, 0x10, 0x20, 0x30];
        let el: &[u8] = &[0x7E, 0x01, 0xAA, 0xBB];
        let fel_rpu = make_profile7_fel_nalu();

        for mel_confirmed in [false, true] {
            let mut buf = build_access_unit(&[idr, el, &fel_rpu]);
            let original = buf.clone();
            let len = buf.len();

            let (code, stats) = convert_access_unit(&mut buf, len, false, mel_confirmed).unwrap_err();
            assert_eq!(code, ERR_FEL_REJECTED);
            assert_eq!(stats.profile, 7);
            assert_eq!(stats.el_type, EL_TYPE_FEL);
            assert_eq!(stats.rpu_refused, 1);
            assert_eq!(buf, original);
        }
    }

    #[test]
    fn fel_profile7_converts_to_profile81_when_allow_fel_enabled() {
        let idr: &[u8] = &[0x26, 0x01, 0x55, 0x66, 0x77];
        let el: &[u8] = &[0x7E, 0x01, 0xAA, 0xBB, 0xCC];
        let fel_rpu = make_profile7_fel_nalu();

        let mut buf = build_access_unit(&[idr, el, &fel_rpu]);
        let input_len = buf.len();
        buf.resize(input_len + 64, 0);

        let (new_len, stats) = convert_access_unit(&mut buf, input_len, true, false).unwrap();
        assert_eq!(stats.profile, 7);
        assert_eq!(stats.el_type, EL_TYPE_FEL);
        assert_eq!(stats.rpu_converted, 1);
        assert_eq!(stats.el_stripped, 1);
        assert_eq!(stats.rpu_refused, 0);

        let units = extract_nalus(&buf[..new_len]);
        assert_eq!(units.len(), 2);
        assert_eq!(units[0], (19, idr.to_vec()));
        assert_eq!(units[1].0, NAL_UNIT_TYPE_RPU);

        let converted_rpu = DoviRpu::parse_unspec62_nalu(&units[1].1).expect("parse converted FEL->8.1 RPU");
        assert_eq!(converted_rpu.dovi_profile, 8);
        assert_eq!(converted_rpu.el_type, None);
        assert!(converted_rpu.header.disable_residual_flag);
    }

    #[test]
    fn unknown_el_profile7_rejected_conservatively_in_mel_only_mode() {
        let idr: &[u8] = &[0x26, 0x01, 0x42, 0x43];
        let unknown_rpu = make_profile7_unknown_el_nalu();

        let mut buf = build_access_unit(&[idr, &unknown_rpu]);
        let original = buf.clone();
        let len = buf.len();

        let (code, stats) = convert_access_unit(&mut buf, len, false, false).unwrap_err();
        assert_eq!(code, ERR_EL_UNKNOWN_REJECTED);
        assert_eq!(stats.profile, 7);
        assert_eq!(stats.el_type, EL_TYPE_UNKNOWN);
        assert_eq!(stats.rpu_refused, 1);
        assert_eq!(buf, original);
    }

    #[test]
    fn capacity_overflow_returns_err_overflow_leaving_buffer_untouched() {
        let idr: &[u8] = &[0x26, 0x01, 0x11, 0x22];
        let mel_rpu = make_profile7_mel_nalu();
        let mut buf = build_access_unit(&[idr, &mel_rpu]);
        let original = buf.clone();
        let len = buf.len();

        // Reject when the output limit is smaller than the converted access unit.
        let (code, stats) = convert_access_unit_with_limit(&mut buf, len, 4, false, false).unwrap_err();
        assert_eq!(code, ERR_OVERFLOW);
        assert_eq!(stats.rpu_refused, 1);
        assert_eq!(buf, original);

        // Also reject invalid size > buf.len().
        let (invalid_code, _) = convert_access_unit(&mut buf, len + 1, false, false).unwrap_err();
        assert_eq!(invalid_code, ERR_INVALID_ARGS);
        assert_eq!(buf, original);
    }

    #[test]
    fn internal_panic_is_caught_as_convert_failed_and_subsequent_calls_succeed() {
        let (code, stats) = catch_convert(|| -> Result<(usize, ConvertStats), (i32, ConvertStats)> {
            SCRATCH.with(|cell| {
                let mut out = cell.borrow_mut();
                out.extend_from_slice(&[1, 2, 3, 4]);
                panic!("simulated internal converter error");
            })
        })
        .unwrap_err();
        assert_eq!(code, ERR_CONVERT_FAILED);
        assert_eq!(stats.rpu_refused, 1);

        // Scratch buffer is released and reusable for the next access unit.
        let vps: &[u8] = &[0x40, 0x01, 0x0C, 0x01, 0xFF, 0xFF];
        let idr: &[u8] = &[0x26, 0x01, 0xAF, 0x11];
        let mel_rpu = make_profile7_mel_nalu();
        let mut buf = build_access_unit(&[vps, idr, &mel_rpu]);
        let input_len = buf.len();
        buf.resize(input_len + 64, 0);
        let (_, next_stats) = convert_access_unit(&mut buf, input_len, false, false).unwrap();
        assert_eq!(next_stats.rpu_converted, 1);
    }
}

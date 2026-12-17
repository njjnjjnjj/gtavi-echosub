import math
import os
import wave
import numpy as np

SR = 48000
DURATION = 45.0
N = int(SR * DURATION)
BPM = 108.0
BEAT = 60.0 / BPM          # 0.55556s
BAR = BEAT * 4.0           # 2.22222s


def midi_to_hz(m):
    return 440.0 * (2.0 ** ((m - 69.0) / 12.0))


def fft_lowpass(sig, cutoff_hz, sr=SR, order=4):
    """Smooth zero-phase Butterworth-magnitude lowpass in frequency domain."""
    n = len(sig)
    freqs = np.fft.rfftfreq(n, 1.0 / sr)
    H = 1.0 / np.sqrt(1.0 + (freqs / max(cutoff_hz, 20.0)) ** (2 * order))
    return np.fft.irfft(np.fft.rfft(sig) * H, n=n)


def fft_bandpass(sig, low_hz, high_hz, sr=SR, order=3):
    n = len(sig)
    freqs = np.fft.rfftfreq(n, 1.0 / sr)
    f_safe = np.maximum(freqs, 1.0)
    H_lp = 1.0 / np.sqrt(1.0 + (freqs / max(high_hz, 40.0)) ** (2 * order))
    H_hp = 1.0 / np.sqrt(1.0 + (max(low_hz, 10.0) / f_safe) ** (2 * order))
    H_hp[0] = 0.0
    return np.fft.irfft(np.fft.rfft(sig) * H_lp * H_hp, n=n)


def add_stereo_delay(L, R, delay_l_s=0.370, delay_r_s=0.555, feedback=0.34, mix=0.28):
    """Warm filtered stereo ping-pong echo."""
    dl = int(delay_l_s * SR)
    dr = int(delay_r_s * SR)
    outL = L.copy()
    outR = R.copy()
    tapL = fft_lowpass(L, 2800.0)
    tapR = fft_lowpass(R, 2800.0)
    gain = mix
    for step in range(1, 5):
        shiftL = dl * step
        shiftR = dr * step
        if shiftL < len(L):
            outL[shiftL:] += (tapR if step % 2 == 1 else tapL)[:-shiftL] * gain
        if shiftR < len(R):
            outR[shiftR:] += (tapL if step % 2 == 1 else tapR)[:-shiftR] * gain
        gain *= feedback
    return outL, outR


def soft_saw(phase):
    """Band-limited-ish warm sawtooth via additive harmonics (1..9)."""
    out = np.zeros_like(phase)
    for k in range(1, 10):
        out += ((-1.0) ** (k + 1)) * np.sin(k * phase) / k
    return out * 0.62


def add_note(bufL, bufR, start_s, dur_s, waveL, waveR):
    i0 = int(start_s * SR)
    if i0 >= N:
        return
    i1 = min(N, i0 + len(waveL))
    seg = i1 - i0
    if seg <= 0:
        return
    bufL[i0:i1] += waveL[:seg]
    bufR[i0:i1] += waveR[:seg]


def make_pad_chord(midis, dur_s, cutoff=1400.0, amp=0.14):
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR
    L = np.zeros(n, dtype=np.float64)
    R = np.zeros(n, dtype=np.float64)
    att = min(0.55, dur_s * 0.25)
    rel = min(0.85, dur_s * 0.35)
    env = np.ones(n, dtype=np.float64)
    na = int(att * SR)
    nr = int(rel * SR)
    if na > 0:
        env[:na] = 0.5 - 0.5 * np.cos(np.pi * np.arange(na) / na)
    if nr > 0:
        env[-nr:] *= 0.5 + 0.5 * np.cos(np.pi * np.arange(nr) / nr)
    lfo = 1.0 + 0.06 * np.sin(2 * np.pi * 0.65 * t)
    for idx, m in enumerate(midis):
        f = midi_to_hz(m)
        fL = f * (1.0 - 0.0028 - 0.0004 * idx)
        fR = f * (1.0 + 0.0028 + 0.0004 * idx)
        phL = 2 * np.pi * fL * t + idx * 0.7
        phR = 2 * np.pi * fR * t + idx * 1.9
        vL = soft_saw(phL) + 0.55 * np.sin(phL)
        vR = soft_saw(phR) + 0.55 * np.sin(phR)
        L += vL
        R += vR
    L = fft_lowpass(L, cutoff) * env * lfo * (amp / max(len(midis), 1))
    R = fft_lowpass(R, cutoff) * env * lfo * (amp / max(len(midis), 1))
    return L, R


def make_bass_note(midi, dur_s, cutoff=680.0, amp=0.22):
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR
    f = midi_to_hz(midi)
    env = np.exp(-t * 8.5)
    att = int(0.004 * SR)
    if att > 0 and att < n:
        env[:att] *= np.linspace(0, 1, att)
    rel = int(0.015 * SR)
    if rel > 0 and rel < n:
        env[-rel:] *= np.linspace(1, 0, rel)
    saw = soft_saw(2 * np.pi * f * t)
    sub = 0.85 * np.sin(2 * np.pi * f * t)
    body = fft_lowpass(saw, cutoff) * 0.75 + sub * 0.65
    sig = body * env * amp
    return sig, sig


def make_arp_bell(midi, dur_s, pan=0.0, amp=0.095):
    """Glass/FM Vice City synth bell."""
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR
    f = midi_to_hz(midi)
    mod_env = np.exp(-t * 9.0)
    amp_env = np.exp(-t * 4.2)
    att = int(0.005 * SR)
    if att > 0 and att < n:
        amp_env[:att] *= np.linspace(0, 1, att)
    mod = 1.6 * mod_env * np.sin(2 * np.pi * (f * 2.0) * t)
    sig = (np.sin(2 * np.pi * f * t + mod) + 0.25 * np.sin(2 * np.pi * f * 3.0 * t) * mod_env) * amp_env * amp
    gL = math.cos((pan + 1.0) * math.pi / 4.0)
    gR = math.sin((pan + 1.0) * math.pi / 4.0)
    return sig * gL, sig * gR


def make_lead_note(midi, dur_s, amp=0.125):
    """Warm singing synthwave poly-lead with gentle vibrato."""
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR
    f = midi_to_hz(midi)
    vib = 1.0 + 0.0045 * np.sin(2 * np.pi * 5.2 * t) * np.minimum(1.0, t / 0.22)
    ph = 2 * np.pi * np.cumsum(f * vib) / SR
    sigL = soft_saw(ph * 0.9985) + 0.5 * np.sin(ph)
    sigR = soft_saw(ph * 1.0015) + 0.5 * np.sin(ph + 0.4)
    env = np.ones(n, dtype=np.float64)
    na = int(min(0.035, dur_s * 0.2) * SR)
    nr = int(min(0.18, dur_s * 0.35) * SR)
    if na > 0:
        env[:na] = np.linspace(0, 1, na)
    if nr > 0:
        env[-nr:] *= np.linspace(1, 0, nr) ** 1.4
    sigL = fft_lowpass(sigL, 2600.0) * env * amp
    sigR = fft_lowpass(sigR, 2600.0) * env * amp
    return sigL, sigR


def make_kick(amp=0.38):
    dur = 0.24
    n = int(dur * SR)
    t = np.arange(n, dtype=np.float64) / SR
    freq = 48.0 + 130.0 * np.exp(-t * 36.0)
    ph = 2 * np.pi * np.cumsum(freq) / SR
    env = np.exp(-t * 14.0)
    click = np.exp(-t * 140.0) * np.sin(2 * np.pi * 1100.0 * t) * 0.28
    sig = (np.sin(ph) * env + click) * amp
    return sig, sig


def make_snare(amp=0.24, rng=None):
    """80s gated-reverb Vice City snare."""
    dur = 0.32
    n = int(dur * SR)
    t = np.arange(n, dtype=np.float64) / SR
    body_f = 185.0 + 75.0 * np.exp(-t * 35.0)
    body = np.sin(2 * np.pi * np.cumsum(body_f) / SR) * np.exp(-t * 18.0) * 0.55
    nL = fft_bandpass(rng.standard_normal(n), 700.0, 6800.0)
    nR = fft_bandpass(rng.standard_normal(n), 700.0, 6800.0)
    gate = np.where(t < 0.19, np.exp(-t * 5.2), np.exp(-0.19 * 5.2) * np.exp(-(t - 0.19) * 32.0))
    L = (body + nL * gate * 0.65) * amp
    R = (body + nR * gate * 0.65) * amp
    return L, R


def make_hat(open_hat=False, amp=0.065, rng=None):
    dur = 0.18 if open_hat else 0.055
    n = int(dur * SR)
    t = np.arange(n, dtype=np.float64) / SR
    noise = fft_bandpass(rng.standard_normal(n), 5500.0, 13000.0)
    env = np.exp(-t * (16.0 if open_hat else 68.0))
    sig = noise * env * amp
    return sig * 0.9, sig * 1.1


def make_whoosh(dur_s=0.95, amp=0.14, rng=None):
    """Smooth cinematic transition riser/whoosh."""
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR
    u = t / dur_s
    env = np.sin(np.pi * u) ** 2.2
    nL = fft_bandpass(rng.standard_normal(n), 320.0, 2200.0)
    nR = fft_bandpass(rng.standard_normal(n), 380.0, 2600.0)
    f = 220.0 + 660.0 * (u ** 1.6)
    tone = np.sin(2 * np.pi * np.cumsum(f) / SR) * 0.18
    return (nL * 0.85 + tone) * env * amp, (nR * 0.85 + tone) * env * amp


def make_ui_chime(midi=79, amp=0.09):
    """Crisp soft harmonic UI cue when HUD subtitle/channel switches."""
    dur = 0.28
    n = int(dur * SR)
    t = np.arange(n, dtype=np.float64) / SR
    f1 = midi_to_hz(midi)
    f2 = midi_to_hz(midi + 7)
    env1 = np.exp(-t * 16.0)
    env2 = np.exp(-np.maximum(0, t - 0.045) * 14.0) * (t >= 0.045)
    sig = (np.sin(2 * np.pi * f1 * t) * env1 + 0.7 * np.sin(2 * np.pi * f2 * t) * env2) * amp
    return sig * 0.95, sig * 1.05


def main():
    rng = np.random.default_rng(20261217)
    padL = np.zeros(N, dtype=np.float64)
    padR = np.zeros(N, dtype=np.float64)
    bassL = np.zeros(N, dtype=np.float64)
    bassR = np.zeros(N, dtype=np.float64)
    arpL = np.zeros(N, dtype=np.float64)
    arpR = np.zeros(N, dtype=np.float64)
    leadL = np.zeros(N, dtype=np.float64)
    leadR = np.zeros(N, dtype=np.float64)
    drumL = np.zeros(N, dtype=np.float64)
    drumR = np.zeros(N, dtype=np.float64)
    sfxL = np.zeros(N, dtype=np.float64)
    sfxR = np.zeros(N, dtype=np.float64)

    chords = [
        ([48, 55, 62, 63, 67], 36, [60, 63, 67, 70, 74, 70, 67, 63]),  # Cm9
        ([44, 51, 56, 60, 67], 32, [56, 60, 63, 67, 72, 67, 63, 60]),  # Abmaj7
        ([51, 55, 58, 62, 67], 39, [58, 63, 67, 70, 74, 70, 67, 63]),  # Ebmaj7
        ([46, 53, 58, 60, 62], 34, [58, 62, 65, 70, 72, 70, 65, 62]),  # Bbadd9
    ]

    total_bars = int(math.ceil(DURATION / BAR))
    for bar_idx in range(total_bars):
        t_bar = bar_idx * BAR
        if t_bar >= DURATION - 0.5:
            break
        chord_notes, bass_root, arp_seq = chords[bar_idx % 4]

        if t_bar < 6.0:
            pad_cut, pad_amp = 1050.0, 0.22
            play_bass, play_drums, play_snare, play_arp = False, False, False, True
            arp_amp = 0.065
        elif t_bar < 13.3:
            pad_cut, pad_amp = 1450.0, 0.20
            play_bass, play_drums, play_snare, play_arp = True, True, False, True
            arp_amp = 0.08
        elif t_bar < 32.5:
            pad_cut, pad_amp = 1900.0, 0.21
            play_bass, play_drums, play_snare, play_arp = True, True, True, True
            arp_amp = 0.095
        elif t_bar < 39.5:
            pad_cut, pad_amp = 1350.0, 0.20
            play_bass, play_drums, play_snare, play_arp = True, True, False, True
            arp_amp = 0.075
        else:
            pad_cut, pad_amp = 1150.0, 0.23
            play_bass, play_drums, play_snare, play_arp = False, False, False, True
            arp_amp = 0.06

        if t_bar >= 39.5:
            chord_notes = [48, 55, 62, 63, 67, 74]

        pL, pR = make_pad_chord(chord_notes, BAR + 0.45, cutoff=pad_cut, amp=pad_amp)
        add_note(padL, padR, t_bar, BAR + 0.45, pL, pR)

        if play_bass:
            step8 = BEAT / 2.0
            for s in range(8):
                ts = t_bar + s * step8
                if ts >= 39.5:
                    break
                m = bass_root + (12 if s in (3, 7) else 0)
                accent = 1.0 if s % 2 == 0 else 0.78
                bL, bR = make_bass_note(m, step8 * 0.92, cutoff=640.0 + (220.0 if t_bar >= 13.3 else 0.0), amp=0.22 * accent)
                add_note(bassL, bassR, ts, step8 * 0.92, bL, bR)

        if play_arp:
            step8 = BEAT / 2.0
            for s in range(8):
                ts = t_bar + s * step8
                if ts < 1.2 or ts >= 43.2:
                    continue
                if t_bar >= 39.5 and s % 2 == 1:
                    continue
                m = arp_seq[s % len(arp_seq)]
                pan = -0.55 + 1.1 * (s / 7.0)
                aL, aR = make_arp_bell(m, 0.55, pan=pan, amp=arp_amp)
                add_note(arpL, arpR, ts, 0.55, aL, aR)

        if play_drums:
            for beat_i in range(4):
                tb = t_bar + beat_i * BEAT
                if tb >= 39.5:
                    break
                kL, kR = make_kick(amp=0.35 if play_snare else 0.26)
                add_note(drumL, drumR, tb, 0.24, kL, kR)
                if play_snare and beat_i in (1, 3):
                    sL, sR = make_snare(amp=0.21, rng=rng)
                    add_note(drumL, drumR, tb, 0.32, sL, sR)
                hL, hR = make_hat(open_hat=(beat_i == 3 and play_snare), amp=0.052, rng=rng)
                add_note(drumL, drumR, tb + BEAT * 0.5, 0.18, hL, hR)
                if play_snare:
                    h2L, h2R = make_hat(open_hat=False, amp=0.032, rng=rng)
                    add_note(drumL, drumR, tb + BEAT * 0.25, 0.055, h2L, h2R)

    melody = [
        (0.0, 1.5, 79), (1.5, 0.5, 77), (2.0, 1.5, 75), (3.5, 0.5, 74),
        (4.0, 2.5, 72), (6.5, 0.5, 74), (7.0, 1.0, 75),
        (8.0, 1.5, 79), (9.5, 0.5, 82), (10.0, 2.0, 79),
        (12.0, 1.5, 77), (13.5, 0.5, 75), (14.0, 2.0, 74),
        (16.0, 1.5, 84), (17.5, 0.5, 82), (18.0, 1.5, 79), (19.5, 0.5, 75),
        (20.0, 2.0, 79), (22.0, 1.0, 77), (23.0, 1.0, 75),
        (24.0, 1.5, 82), (25.5, 0.5, 79), (26.0, 2.0, 75),
        (28.0, 3.5, 74),
    ]
    t_mel_start = 6 * BAR
    for b_off, b_dur, midi in melody:
        ts = t_mel_start + b_off * BEAT
        dur = b_dur * BEAT
        if ts < 32.2:
            lL, lR = make_lead_note(midi, dur * 0.96, amp=0.105)
            add_note(leadL, leadR, ts, dur * 0.96, lL, lR)

    for t_w, amp_w in [(2.3, 0.13), (6.1, 0.14), (13.6, 0.16), (24.6, 0.15), (32.1, 0.13), (39.1, 0.14)]:
        wL, wR = make_whoosh(0.85, amp=amp_w, rng=rng)
        add_note(sfxL, sfxR, t_w, 0.85, wL, wR)

    for t_c, m_c in [(2.8, 72), (17.5, 79), (21.2, 82), (35.0, 75), (40.3, 79)]:
        cL, cR = make_ui_chime(midi=m_c, amp=0.075)
        add_note(sfxL, sfxR, t_c, 0.28, cL, cR)

    arpL, arpR = add_stereo_delay(arpL, arpR, delay_l_s=BEAT * 0.75, delay_r_s=BEAT * 1.0, feedback=0.35, mix=0.32)
    leadL, leadR = add_stereo_delay(leadL, leadR, delay_l_s=BEAT * 0.5, delay_r_s=BEAT * 0.75, feedback=0.32, mix=0.28)

    t_all = np.arange(N, dtype=np.float64) / SR
    in_groove = (t_all >= 13.3) & (t_all < 39.5)
    beat_phase = np.mod(t_all, BEAT) / BEAT
    duck = 1.0 - 0.26 * np.exp(-beat_phase * 7.5)
    sc = np.where(in_groove, duck, 1.0)
    padL *= sc
    padR *= sc

    mixL = padL + bassL + arpL + leadL + drumL + sfxL
    mixR = padR + bassR + arpR + leadR + drumR + sfxR

    fi = int(0.8 * SR)
    fo = int(2.6 * SR)
    mixL[:fi] *= np.linspace(0.0, 1.0, fi) ** 1.5
    mixR[:fi] *= np.linspace(0.0, 1.0, fi) ** 1.5
    mixL[-fo:] *= np.linspace(1.0, 0.0, fo) ** 1.8
    mixR[-fo:] *= np.linspace(1.0, 0.0, fo) ** 1.8

    peak = max(np.max(np.abs(mixL)), np.max(np.abs(mixR)), 1e-6)
    drive = 1.35 / peak
    mixL = np.tanh(mixL * drive) * 0.88
    mixR = np.tanh(mixR * drive) * 0.88

    out_dir = os.path.dirname(os.path.abspath(__file__))
    wav_path = os.path.join(out_dir, "soundtrack.wav")
    stereo = np.empty(N * 2, dtype=np.int16)
    stereo[0::2] = np.clip(mixL * 32767.0, -32768, 32767).astype(np.int16)
    stereo[1::2] = np.clip(mixR * 32767.0, -32768, 32767).astype(np.int16)
    with wave.open(wav_path, "wb") as wf:
        wf.setnchannels(2)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        wf.writeframes(stereo.tobytes())
    print(f"Wrote {wav_path} ({os.path.getsize(wav_path) / (1024 * 1024):.2f} MB)")


if __name__ == "__main__":
    main()

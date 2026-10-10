package com.simoesctt.cttrecorder;

/**
 * CTT engine in pure Java. Same math as the C and Python versions.
 * Produces: STFT (uniform bins), 24 Riemann zero projections per channel,
 * and time-domain projection energies.
 */
public final class CTTEngine {

    public static class Result {
        public int freqBins;
        public int nFrames;
        public float[] freqs;
        public float[] times;

        // STFT per channel (row-major [freqBins][nFrames])
        public float[] realCh0, imagCh0;
        public float[] realCh1, imagCh1;

        // Per-zero projections
        public float[] projEnergy0 = new float[CTTConstants.N_ZEROS];
        public float[] projEnergy1 = new float[CTTConstants.N_ZEROS];
        public float[] projFreqs0  = new float[CTTConstants.N_ZEROS];
        public float[] projFreqs1  = new float[CTTConstants.N_ZEROS];
        public float[] projZeros   = new float[CTTConstants.N_ZEROS];

        public float[] binMag0,   binPhase0;
        public float[] binMag1,   binPhase1;

        // NEW: per-zero 2D arrays matching Python
        public float[] projBinMag0,  projBinMag1;
        public float[] projBinPhase0,projBinPhase1;
        public float[] projTimeEnergy0, projTimeEnergy1;
        public float[] projTimePhase0,  projTimePhase1;

        public int     nProjFrames;
    }

    /** Encode stereo audio into the CTT representation. */
    public static Result encode(short[] audioInterleaved, int nChannels) {
        int totalFrames = audioInterleaved.length / nChannels;
        float[] ch0 = new float[totalFrames];
        float[] ch1 = new float[totalFrames];
        for (int i = 0; i < totalFrames; ++i) {
            ch0[i] = audioInterleaved[i * nChannels] / 32768f;
            ch1[i] = (nChannels > 1 ? audioInterleaved[i * nChannels + 1] : ch0[i]) / 32768f;
        }
        return encode(ch0, ch1);
    }

    public static Result encode(float[] ch0, float[] ch1) {
        Result r = new Result();
        int N = CTTConstants.FFT_SIZE;
        int hop = CTTConstants.HOP_SIZE;
        int n = ch0.length;

        int nFrames = (n > N) ? ((n - N) / hop + 1) : 1;
        int freqBins = N / 2 + 1;
        r.freqBins = freqBins;
        r.nFrames = nFrames;
        r.freqs = new float[freqBins];
        for (int b = 0; b < freqBins; ++b)
            r.freqs[b] = b * (float)CTTConstants.SAMPLE_RATE / N;
        r.times = new float[nFrames];
        for (int f = 0; f < nFrames; ++f)
            r.times[f] = f * (float)hop / CTTConstants.SAMPLE_RATE;

        // Hann window
        double[] win = new double[N];
        for (int i = 0; i < N; ++i)
            win[i] = 0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / (N - 1)));

        // Allocate STFT matrices
        r.realCh0 = new float[freqBins * nFrames];
        r.imagCh0 = new float[freqBins * nFrames];
        r.realCh1 = new float[freqBins * nFrames];
        r.imagCh1 = new float[freqBins * nFrames];

        // FFT per frame
        double[] re = new double[N];
        double[] im = new double[N];
        for (int f = 0; f < nFrames; ++f) {
            int s = f * hop;
            for (int i = 0; i < N; ++i) {
                re[i] = ch0[s + i] * win[i];
                im[i] = 0.0;
            }
            fft(re, im, false);
            for (int b = 0; b < freqBins; ++b) {
                r.realCh0[b * nFrames + f] = (float)re[b];
                r.imagCh0[b * nFrames + f] = (float)im[b];
            }
            for (int i = 0; i < N; ++i) {
                re[i] = ch1[s + i] * win[i];
                im[i] = 0.0;
            }
            fft(re, im, false);
            for (int b = 0; b < freqBins; ++b) {
                r.realCh1[b * nFrames + f] = (float)re[b];
                r.imagCh1[b * nFrames + f] = (float)im[b];
            }
        }

        // Projections per channel
        r.binMag0 = new float[CTTConstants.N_ZEROS * nFrames];
        r.binPhase0 = new float[CTTConstants.N_ZEROS * nFrames];
        r.binMag1 = new float[CTTConstants.N_ZEROS * nFrames];
        r.binPhase1 = new float[CTTConstants.N_ZEROS * nFrames];

        int nAudio = ch0.length;
        r.nProjFrames = (nAudio > N) ? ((nAudio - N) / hop + 1) : 1;
        int npf = r.nProjFrames;

        r.projBinMag0    = new float[CTTConstants.N_ZEROS * nFrames];
        r.projBinPhase0  = new float[CTTConstants.N_ZEROS * nFrames];
        r.projBinMag1    = new float[CTTConstants.N_ZEROS * nFrames];
        r.projBinPhase1  = new float[CTTConstants.N_ZEROS * nFrames];
        r.projTimeEnergy0 = new float[CTTConstants.N_ZEROS * npf];
        r.projTimePhase0  = new float[CTTConstants.N_ZEROS * npf];
        r.projTimeEnergy1 = new float[CTTConstants.N_ZEROS * npf];
        r.projTimePhase1  = new float[CTTConstants.N_ZEROS * npf];

        projectChannel(ch0, r.realCh0, r.imagCh0, nFrames, freqBins,
                       r.projEnergy0, r.projFreqs0,
                       r.projBinMag0, r.projBinPhase0,
                       r.projTimeEnergy0, r.projTimePhase0);
        projectChannel(ch1, r.realCh1, r.imagCh1, nFrames, freqBins,
                       r.projEnergy1, r.projFreqs1,
                       r.projBinMag1, r.projBinPhase1,
                       r.projTimeEnergy1, r.projTimePhase1);

        for (int i = 0; i < CTTConstants.N_ZEROS; ++i)
            r.projZeros[i] = (float)CTTConstants.RIEMANN_ZEROS_24[i];

        return r;
    }

    private static void projectChannel(float[] audio,
                                       float[] reZ, float[] imZ,
                                       int nFrames, int freqBins,
                                       float[] outEnergy, float[] outFreqs,
                                       float[] outBinMag, float[] outBinPhase,
                                       float[] outTimeEnergy, float[] outTimePhase) {
        int N = CTTConstants.FFT_SIZE;
        int hop = CTTConstants.HOP_SIZE;
        double sr = CTTConstants.SAMPLE_RATE;

        // Precompute exp(-2j*pi*f*t) once per audio sample — Python does this
        // as one big vector per zero; we loop.
        int nAudio = audio.length;
        int nProjFrames = (nAudio > N) ? ((nAudio - N) / hop + 1) : 1;

        double[] basisRe = new double[nAudio];
        double[] basisIm = new double[nAudio];

        for (int idx = 0; idx < CTTConstants.N_ZEROS; ++idx) {
            double zeroFreq = CTTConstants.SCALED_ZEROS[idx];
            outFreqs[idx] = (float)zeroFreq;

            // Closest STFT bin (same as Python)
            int bestBin = 0;
            double bestD = Double.MAX_VALUE;
            for (int b = 0; b < freqBins; ++b) {
                double d = Math.abs(b * sr / N - zeroFreq);
                if (d < bestD) { bestD = d; bestBin = b; }
            }

            // Bin magnitude + phase across frames — matches Python exactly
            double sumSq = 0;
            for (int f = 0; f < nFrames; ++f) {
                double re = reZ[bestBin * nFrames + f];
                double im = imZ[bestBin * nFrames + f];
                double m = Math.sqrt(re * re + im * im);
                outBinMag[idx * nFrames + f] = (float)m;
                outBinPhase[idx * nFrames + f] = (float)Math.atan2(im, re);
                sumSq += m * m;
            }
            outEnergy[idx] = (float)Math.sqrt(sumSq / Math.max(nFrames, 1));

            // Direct time-domain projection — Python does this on the raw audio
            // basis[n] = exp(-2j*pi*f*t_n), projection[n] = audio[n] * basis[n]
            for (int n = 0; n < nAudio; ++n) {
                double t = n / sr;
                double ph = -2.0 * Math.PI * zeroFreq * t;
                basisRe[n] = Math.cos(ph);
                basisIm[n] = Math.sin(ph);
            }

            // Windowed loop: for each hop-sized segment, sum projection
            // and take magnitude/phase — matches Python
            for (int fi = 0; fi < nProjFrames; ++fi) {
                int s = fi * hop;
                double accRe = 0, accIm = 0;
                int segEnd = Math.min(s + N, nAudio);
                for (int i = s; i < segEnd; ++i) {
                    double a = audio[i];
                    double br = basisRe[i];
                    double bi = basisIm[i];
                    accRe += a * br;
                    accIm += a * bi;
                }
                double mag = Math.sqrt(accRe * accRe + accIm * accIm) / N;
                double ang = Math.atan2(accIm, accRe);
                outTimeEnergy[idx * nProjFrames + fi] = (float)mag;
                outTimePhase [idx * nProjFrames + fi] = (float)ang;
            }
        }
    }

    /** Iterative FFT — forward when invert=false, inverse when invert=true. */
    private static void fft(double[] re, double[] im, boolean invert) {
        int n = re.length;
        // bit reversal
        for (int i = 1, j = 0; i < n; ++i) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = 2 * Math.PI / len * (invert ? 1 : -1);
            double wlenRe = Math.cos(ang), wlenIm = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double wRe = 1, wIm = 0;
                for (int j = 0; j < len / 2; ++j) {
                    double uRe = re[i + j], uIm = im[i + j];
                    double vRe = re[i + j + len / 2] * wRe - im[i + j + len / 2] * wIm;
                    double vIm = re[i + j + len / 2] * wIm + im[i + j + len / 2] * wRe;
                    re[i + j] = uRe + vRe;
                    im[i + j] = uIm + vIm;
                    re[i + j + len / 2] = uRe - vRe;
                    im[i + j + len / 2] = uIm - vIm;
                    double nwRe = wRe * wlenRe - wIm * wlenIm;
                    wIm = wRe * wlenIm + wIm * wlenRe;
                    wRe = nwRe;
                }
            }
        }
        if (invert) {
            for (int i = 0; i < n; ++i) { re[i] /= n; im[i] /= n; }
        }
    }

    private CTTEngine() {}

// ============================================================================
// Reconstruction: inverse STFT + temporal wedge filter.
// Produces the analog waveform from the CTT representation.
// ============================================================================
public static float[] decode(Result r, boolean applyWedge, int sampleRate) {
    if (r == null) return null;

    int N = CTTConstants.FFT_SIZE;
    int hop = CTTConstants.HOP_SIZE;
    int nFrames = r.nFrames;
    int freqBins = r.freqBins;
    int outLen = (nFrames - 1) * hop + N;

    // Window (Hann)
    double[] win = new double[N];
    for (int i = 0; i < N; ++i)
        win[i] = 0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / (N - 1)));

    // Precompute wedge filter mask per bin
    boolean[] wedgePass = null;
    if (applyWedge) {
        wedgePass = new boolean[freqBins];
        for (int b = 0; b < freqBins; ++b) {
            double omega = 2.0 * Math.PI * r.freqs[b];
            double wedge = Math.cos(CTTConstants.ALPHA_RH * omega * CTTConstants.TAU_W)
                         - CTTConstants.ALPHA_RH / (2.0 * Math.PI);
            wedgePass[b] = wedge > 0.0;
        }
    }

    // Accumulate overlap-add for channel 0 (or average of both)
    double[] accum = new double[outLen];
    double[] norm  = new double[outLen];

    double[] re = new double[N];
    double[] im = new double[N];

    for (int f = 0; f < nFrames; ++f) {
        // Build the full spectrum from real/imag of ch0 (and optionally ch1 average)
        for (int b = 0; b < freqBins; ++b) {
            double reVal = r.realCh0[b * nFrames + f];
            double imVal = r.imagCh0[b * nFrames + f];
            if (applyWedge && !wedgePass[b]) { reVal = 0; imVal = 0; }
            re[b] = reVal;
            im[b] = imVal;
        }
        // Mirror for the negative frequencies (Hermitian symmetry)
        for (int b = 1; b < N / 2; ++b) {
            re[N - b] =  re[b];
            im[N - b] = -im[b];
        }

        // Inverse FFT
        fft(re, im, true);

        int s = f * hop;
        for (int i = 0; i < N; ++i) {
            if (s + i >= outLen) break;
            double w = win[i];
            accum[s + i] += re[i] * w;
            norm [s + i] += w * w;
        }
    }

    // Normalize + find peak
    double peak = 0;
    float[] out = new float[outLen];
    for (int i = 0; i < outLen; ++i) {
        double v = (norm[i] > 1e-10) ? accum[i] / norm[i] : 0;
        out[i] = (float) v;
        double a = Math.abs(v);
        if (a > peak) peak = a;
    }
    if (peak > 0) {
        float scale = (float) (0.95 / peak);
        for (int i = 0; i < outLen; ++i) out[i] *= scale;
    }
    return out;

}
/** Convert mono float[] to interleaved stereo PCM16. */
public static short[] monoToStereoPcm16(float[] mono) {
    short[] out = new short[mono.length * 2];
    for (int i = 0; i < mono.length; ++i) {
        int s = (int) (mono[i] * 32767);
        if (s > 32767) s = 32767;
        if (s < -32768) s = -32768;
        out[i * 2]     = (short) s;
        out[i * 2 + 1] = (short) s;
    }
    return out;
}
}

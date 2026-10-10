package com.simoesctt.cttrecorder;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "CTTRecorder";
    private static final int REQ_RECORD = 1001;
    private static final int REQ_IMPORT = 1002;
    private static final int REQ_LOAD_NPZ = 1003;

    private WaveformView waveform;
    private RiemannView riemann;
    private TextView status;
    private Button btnRecord, btnStop, btnPlay, btnImport, btnExportWav, btnShare;

    private volatile boolean recording = false;
    private AudioRecord recorder;
    private Thread recordThread;
    private ArrayList<short[]> recordChunks = new ArrayList<>();
    private short[] recordedSamples;
    private int recordedChannels = 2;
    private int recordedSampleRate = CTTConstants.SAMPLE_RATE;
    private CTTEngine.Result lastResult;
    private String lastNpzPath = null;

    private volatile boolean playing = false;
    private AudioTrack activeTrack;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF080B10);
        root.setPadding(16, 16, 16, 16);

        TextView title = new TextView(this);
        title.setText("CTT RECORDER");
        title.setTextColor(0xFF3DD6D0);
        title.setTextSize(22);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(String.format(Locale.US,
            "α_RH = %.7f   τ_w = 11 ns   %d Hz",
            CTTConstants.ALPHA_RH, CTTConstants.SAMPLE_RATE));
        sub.setTextColor(0xFF556070);
        sub.setTextSize(12);
        root.addView(sub);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        btnRecord = new Button(this); btnRecord.setText("● REC");
        btnStop   = new Button(this); btnStop.setText("■ STOP"); btnStop.setEnabled(false);
        btnPlay   = new Button(this); btnPlay.setText("▶ PLAY"); btnPlay.setEnabled(false);
        btnImport = new Button(this); btnImport.setText("📂 WAV");
        row1.addView(btnRecord); row1.addView(btnStop);
        row1.addView(btnPlay);   row1.addView(btnImport);
        root.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        btnExportWav = new Button(this); btnExportWav.setText("💿 WAV");    btnExportWav.setEnabled(false);
        Button btnWhitePaper = new Button(this); btnWhitePaper.setText("📄 PAPER");
        btnShare = new Button(this); btnShare.setText("📤 SHARE"); btnShare.setEnabled(false);
        row2.addView(btnExportWav);
        row2.addView(btnShare);
        row2.addView(btnWhitePaper);
        btnWhitePaper.setOnClickListener(v ->
            startActivity(new Intent(MainActivity.this, WhitePaperActivity.class)));
        btnShare.setOnClickListener(v -> shareRecording());
        root.addView(row2);

        waveform = new WaveformView(this);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 260);
        wp.topMargin = 16;
        waveform.setLayoutParams(wp);
        root.addView(waveform);

        riemann = new RiemannView(this);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 260);
        rp.topMargin = 16;
        riemann.setLayoutParams(rp);
        root.addView(riemann);

        status = new TextView(this);
        status.setText("READY");
        status.setTextColor(0xFF3DD6D0);
        status.setTextSize(12);
        status.setPadding(0, 16, 0, 0);
        root.addView(status);

        setContentView(root);

        btnRecord.setOnClickListener(v -> startRecording());
        btnStop.setOnClickListener(v -> stopRecording());
        btnPlay.setOnClickListener(v -> playRecording());
        btnImport.setOnClickListener(v -> importAudio());
        btnExportWav.setOnClickListener(v -> exportWav());

        requestMicPermission();
    }

    private void requestMicPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD);
        }
    }

    /* ---------- RECORD ---------- */

    private void startRecording() {
        if (recording) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestMicPermission();
            return;
        }

        recording = true;
        btnRecord.setEnabled(false);
        btnStop.setEnabled(true);
        btnPlay.setEnabled(false);
        btnExportWav.setEnabled(false);
        status.setText("RECORDING ...");

        // Use device-native sample rate for reliability
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        String nativeRateStr = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE);
        int nativeRate = CTTConstants.SAMPLE_RATE;
        if (nativeRateStr != null) {
            try { nativeRate = Integer.parseInt(nativeRateStr); } catch (Exception ignored) {}
        }

        int minBuf = AudioRecord.getMinBufferSize(nativeRate,
            AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(minBuf * 2, 8192);

        try {
            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC,
                nativeRate, AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT, bufSize);
        } catch (Exception e) {
            status.setText("AudioRecord init failed: " + e.getMessage());
            recording = false;
            btnRecord.setEnabled(true);
            btnStop.setEnabled(false);
            return;
        }

        recordedChannels = 2;
        recordedSampleRate = nativeRate;
        recordChunks.clear();
        recorder.startRecording();

        recordThread = new Thread(() -> {
            short[] buf = new short[bufSize / 2];
            while (recording) {
                int n = recorder.read(buf, 0, buf.length);
                if (n > 0) {
                    short[] copy = new short[n];
                    System.arraycopy(buf, 0, copy, 0, n);
                    synchronized (recordChunks) { recordChunks.add(copy); }
                }
            }
        });
        recordThread.start();
    }

    private void stopRecording() {
        if (!recording) return;
        recording = false;
        btnRecord.setEnabled(true);
        btnStop.setEnabled(false);
        status.setText("STOPPED — encoding CTT ...");

        try {
            if (recorder != null) { recorder.stop(); recorder.release(); recorder = null; }
            if (recordThread != null) recordThread.join(1000);
        } catch (Exception e) { Log.e(TAG, "stop err", e); }

        int total = 0;
        synchronized (recordChunks) {
            for (short[] c : recordChunks) total += c.length;
        }
        recordedSamples = new short[total];
        int off = 0;
        synchronized (recordChunks) {
            for (short[] c : recordChunks) {
                System.arraycopy(c, 0, recordedSamples, off, c.length);
                off += c.length;
            }
            recordChunks.clear();
        }

        if (recordedSamples.length < CTTConstants.FFT_SIZE * recordedChannels) {
            status.setText("Too short (" + recordedSamples.length + " samples)");
            return;
        }

        waveform.setAudio(recordedSamples, recordedChannels);
        btnPlay.setEnabled(true);

        encodeAndSaveNpz(recordedSamples, recordedChannels, recordedSampleRate);
    }

    /** Encode PCM samples to CTT and immediately save the NPZ file to Downloads. */
    private void encodeAndSaveNpz(short[] samples, int channels, int sr) {
        final short[] pcm = samples;
        final int ch = channels;
        final int sampleRate = sr;

        new Thread(() -> {
            try {
                CTTEngine.Result r = CTTEngine.encode(pcm, ch);
                lastResult = r;

                String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                File dir = new File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, "ctt_rec_" + ts + ".ctt.npz");
                lastNpzPath = out.getAbsolutePath();

                String meta = "{"
                    + "\"version\":\"CTT Android v1.0\","
                    + "\"sample_rate\":" + sampleRate + ","
                    + "\"channels\":2,"
                    + "\"alpha_RH\":" + CTTConstants.ALPHA_RH + ","
                    + "\"tau_w_ns\":11.0,"
                    + "\"fft_size\":" + CTTConstants.FFT_SIZE + ","
                    + "\"hop_size\":" + CTTConstants.HOP_SIZE + ","
                    + "\"timestamp\":\"" + ts + "\""
                    + "}";

                CTTNpzWriter.write(out.getAbsolutePath(),
                    r.realCh0, r.imagCh0, r.realCh1, r.imagCh1,
                    r.freqBins, r.nFrames, r.freqs, r.times,
                    r.projEnergy0, r.projEnergy1,
                    r.projFreqs0, r.projFreqs1, r.projZeros,
                    r.projBinMag0, r.projBinMag1,
                    r.projBinPhase0, r.projBinPhase1,
                    r.projTimeEnergy0, r.projTimeEnergy1,
                    r.nProjFrames, meta);

                runOnUiThread(() -> {
                    riemann.setEnergies(r.projEnergy0);
                    btnExportWav.setEnabled(true);
                    if (btnShare != null) btnShare.setEnabled(true);
                    int top = topZero(r.projEnergy0);
                    status.setText(String.format(Locale.US,
                        "SAVED ctt_rec_%s.ctt.npz  |  top ζ: ζ%d (%.1f Hz)",
                        ts, top, CTTConstants.SCALED_ZEROS[top - 1]));
                });
            } catch (Throwable t) {
                Log.e(TAG, "encode/save err", t);
                runOnUiThread(() -> status.setText("Encode/save failed: " + t.getMessage()));
            }
        }).start();
    }



    /* ---------- ENCODE ---------- */



    private int topZero(float[] energies) {
        int best = 0;
        for (int i = 1; i < energies.length; ++i)
            if (energies[i] > energies[best]) best = i;
        return best + 1;
    }

    /* ---------- PLAYBACK (fixed) ---------- */

    private void playRecording() {
        if (lastNpzPath == null || !new File(lastNpzPath).exists()) {
            status.setText("No CTT file to play (record or load first)");
            return;
        }
        if (playing) { stopPlayback(); return; }

        status.setText("Decoding CTT for playback ...");

        final String npzPath = lastNpzPath;
        final int sr = recordedSampleRate;

        new Thread(() -> {
            try {
                CTTNpzReader.Loaded L = CTTNpzReader.read(npzPath);
                if (L == null || L.result == null || L.result.realCh0 == null) {
                    runOnUiThread(() -> status.setText("NPZ read failed"));
                    return;
                }
                float[] mono = CTTEngine.decode(L.result, true, sr);
                if (mono == null || mono.length == 0) {
                    runOnUiThread(() -> status.setText("Decode returned empty"));
                    return;
                }
                short[] pcm = CTTEngine.monoToStereoPcm16(mono);

                int peak = 0;
                for (short s : pcm) { int a = Math.abs(s); if (a > peak) peak = a; }
                final int peakFinal = peak;

                int minBuf = AudioTrack.getMinBufferSize(sr,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);
                if (minBuf <= 0) minBuf = 4096;
                int bufBytes = Math.max(minBuf * 2, 8192);

                AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                    .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build())
                    .setBufferSizeInBytes(bufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();

                if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                    track.release();
                    runOnUiThread(() -> status.setText("AudioTrack init failed"));
                    return;
                }

                activeTrack = track;
                playing = true;
                runOnUiThread(() -> {
                    status.setText("PLAYING CTT | peak=" + peakFinal + " sr=" + sr);
                    btnPlay.setText("⏸ STOP");
                });

                track.play();
                int off = 0;
                while (playing && off < pcm.length) {
                    int n = Math.min(2048, pcm.length - off);
                    int written = track.write(pcm, off, n);
                    if (written <= 0) break;
                    off += written;
                }
                int durationMs = (int) (1000.0 * (pcm.length / 2) / sr) + 400;
                Thread.sleep(durationMs);

                try { track.stop(); } catch (Exception ignored) {}
                try { track.release(); } catch (Exception ignored) {}
                activeTrack = null;
                playing = false;
                runOnUiThread(() -> {
                    btnPlay.setText("▶ PLAY");
                    status.setText("PLAYBACK DONE");
                });
            } catch (Throwable t) {
                Log.e(TAG, "play err", t);
                playing = false;
                runOnUiThread(() -> {
                    btnPlay.setText("▶ PLAY");
                    status.setText("Play error: " + t.getMessage());
                });
            }
        }).start();
    }


    private short[] resampleStereo(short[] src, int srcRate, int dstRate) {
        int srcFrames = src.length / 2;
        int dstFrames = (int) Math.round(srcFrames * (double) dstRate / srcRate);
        short[] out = new short[dstFrames * 2];
        double ratio = (double) srcRate / dstRate;
        for (int i = 0; i < dstFrames; ++i) {
            double pos = i * ratio;
            int i0 = (int) pos;
            int i1 = Math.min(i0 + 1, srcFrames - 1);
            double frac = pos - i0;
            out[i*2]   = (short) (src[i0*2]   + frac * (src[i1*2]   - src[i0*2]));
            out[i*2+1] = (short) (src[i0*2+1] + frac * (src[i1*2+1] - src[i0*2+1]));
        }
        return out;
    }


    private void stopPlayback() {
        playing = false;
        if (activeTrack != null) {
            try { activeTrack.pause(); activeTrack.flush(); } catch (Exception ignored) {}
        }
        btnPlay.setText("▶ PLAY");
        status.setText("STOPPED");
    }

    /* ---------- LOAD NPZ ---------- */



    /* ---------- IMPORT ---------- */

    private void importAudio() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
        intent.putExtra("android.content.extra.SHOW_ADVANCED", true);
        startActivityForResult(Intent.createChooser(intent, "Pick WAV or NPZ"), REQ_IMPORT);
    }

    @Override
    protected void onActivityResult(int reqCode, int resCode, Intent data) {
        super.onActivityResult(reqCode, resCode, data);
        if (reqCode != REQ_IMPORT || resCode != RESULT_OK || data == null) return;

        Uri uri = data.getData();
        if (uri == null) return;

        // Copy content:// to a temp file so we can inspect magic bytes.
        final File tmp = new File(getCacheDir(), "import_tmp");
        try (InputStream in = getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
        } catch (Exception e) {
            status.setText("Read failed: " + e.getMessage());
            return;
        }

        // Detect NPZ: ZIP magic "PK" (0x50 0x4B)
        boolean isNpz = false;
        try (FileInputStream fis = new FileInputStream(tmp)) {
            byte[] hdr = new byte[2];
            if (fis.read(hdr) == 2) isNpz = (hdr[0] == 'P' && hdr[1] == 'K');
        } catch (Exception ignored) {}

        if (isNpz) {
            status.setText("Loading NPZ ...");
            new Thread(() -> {
                try {
                    CTTNpzReader.Loaded L = CTTNpzReader.read(tmp.getAbsolutePath());
                    if (L == null || L.result == null || L.result.realCh0 == null) {
                        runOnUiThread(() -> status.setText("NPZ read failed"));
                        return;
                    }
                    lastResult = L.result;
                    lastNpzPath = tmp.getAbsolutePath();

                    int sr = 48000;
                    if (L.metadata != null) {
                        int idx = L.metadata.indexOf("\"sample_rate\":");
                        if (idx >= 0) {
                            int s2 = idx + 14, e2 = s2;
                            while (e2 < L.metadata.length() &&
                                   Character.isDigit(L.metadata.charAt(e2))) e2++;
                            try { sr = Integer.parseInt(L.metadata.substring(s2, e2)); } catch (Exception ignored) {}
                        }
                    }
                    recordedSampleRate = sr;

                    // Show the CTT reconstruction as the waveform
                    float[] mono = CTTEngine.decode(L.result, true, sr);
                    short[] pcm = CTTEngine.monoToStereoPcm16(mono);
                    recordedSamples = pcm;
                    recordedChannels = 2;

                    runOnUiThread(() -> {
                        waveform.setAudio(pcm, 2);
                        riemann.setEnergies(L.result.projEnergy0);
                        btnPlay.setEnabled(true);
                        btnExportWav.setEnabled(true);
                        int top = topZero(L.result.projEnergy0);
                        status.setText(String.format(Locale.US,
                            "LOADED NPZ  |  %d frames, %d bins  |  top ζ: ζ%d (%.1f Hz)",
                            L.result.nFrames, L.result.freqBins,
                            top, CTTConstants.SCALED_ZEROS[top - 1]));
                    });
                } catch (Throwable t) {
                    Log.e(TAG, "load npz err", t);
                    runOnUiThread(() -> status.setText("Load NPZ failed: " + t.getMessage()));
                }
            }).start();
            return;
        }

        // Otherwise treat as WAV/audio
        new Thread(() -> {
            try {
                short[] pcm = decodeAudioUri(uri);
                if (pcm == null || pcm.length == 0) {
                    runOnUiThread(() -> status.setText("Import failed: no audio"));
                    return;
                }
                recordedSamples = pcm;
                recordedChannels = 2;
                recordedSampleRate = CTTConstants.SAMPLE_RATE;
                runOnUiThread(() -> {
                    waveform.setAudio(pcm, 2);
                    btnPlay.setEnabled(true);
                    status.setText(String.format(Locale.US,
                        "IMPORTED  |  %d samples (%.1fs) — encoding ...",
                        pcm.length, (double) pcm.length / (2.0 * CTTConstants.SAMPLE_RATE)));
                });
                encodeAndSaveNpz(pcm, 2, CTTConstants.SAMPLE_RATE);
            } catch (Throwable t) {
                Log.e(TAG, "import err", t);
                runOnUiThread(() -> status.setText("Import failed: " + t.getMessage()));
            }
        }).start();
    }


    /** Decode any audio URI to PCM stereo 16-bit @ 48 kHz using MediaExtractor + MediaCodec. */
    private short[] decodeAudioUri(Uri uri) throws Exception {
        android.media.MediaExtractor extractor = new android.media.MediaExtractor();
        extractor.setDataSource(this, uri, null);
        int trackIdx = -1;
        android.media.MediaFormat fmt = null;
        for (int i = 0; i < extractor.getTrackCount(); ++i) {
            android.media.MediaFormat f = extractor.getTrackFormat(i);
            String mime = f.getString(android.media.MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) {
                trackIdx = i; fmt = f; break;
            }
        }
        if (trackIdx < 0) return null;
        extractor.selectTrack(trackIdx);

        String mime = fmt.getString(android.media.MediaFormat.KEY_MIME);
        android.media.MediaCodec codec = android.media.MediaCodec.createDecoderByType(mime);
        codec.configure(fmt, null, null, 0);
        codec.start();

        int srcRate = fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE);
        int srcCh = fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT);

        // Decode all to a growing PCM list
        ArrayList<short[]> chunks = new ArrayList<>();
        android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();
        boolean inputDone = false, outputDone = false;
        long timeoutUs = 10000;
        ByteBuffer outBuf = null;

        while (!outputDone) {
            if (!inputDone) {
                int inIdx = codec.dequeueInputBuffer(timeoutUs);
                if (inIdx >= 0) {
                    ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                    int sz = extractor.readSampleData(inBuf, 0);
                    if (sz < 0) {
                        codec.queueInputBuffer(inIdx, 0, 0, 0,
                            android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inputDone = true;
                    } else {
                        codec.queueInputBuffer(inIdx, 0, sz, extractor.getSampleTime(), 0);
                        extractor.advance();
                    }
                }
            }
            int outIdx = codec.dequeueOutputBuffer(info, timeoutUs);
            if (outIdx >= 0) {
                outBuf = codec.getOutputBuffer(outIdx);
                if (info.size > 0) {
                    byte[] bytes = new byte[info.size];
                    outBuf.position(info.offset);
                    outBuf.limit(info.offset + info.size);
                    outBuf.get(bytes);
                    short[] s = new short[bytes.length / 2];
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
                    chunks.add(s);
                }
                codec.releaseOutputBuffer(outIdx, false);
                if ((info.flags & android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0)
                    outputDone = true;
            } else if (outIdx == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                android.media.MediaFormat out = codec.getOutputFormat();
                if (out.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE))
                    srcRate = out.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE);
                if (out.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT))
                    srcCh = out.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT);
            }
        }
        codec.stop(); codec.release();
        extractor.release();

        // Flatten
        int total = 0;
        for (short[] c : chunks) total += c.length;
        short[] flat = new short[total];
        int off = 0;
        for (short[] c : chunks) { System.arraycopy(c, 0, flat, off, c.length); off += c.length; }

        // Resample to 48k stereo if needed
        short[] stereo48 = toStereo48(flat, srcRate, srcCh);
        return stereo48;
    }

    /** Simple linear resampler + channel conversion to stereo 48k. */
    private short[] toStereo48(short[] src, int srcRate, int srcCh) {
        int srcFrames = src.length / srcCh;
        int dstFrames = (int) Math.round(srcFrames * (double) CTTConstants.SAMPLE_RATE / srcRate);
        short[] out = new short[dstFrames * 2];
        for (int i = 0; i < dstFrames; ++i) {
            double srcPos = (double) i * srcRate / CTTConstants.SAMPLE_RATE;
            int i0 = (int) srcPos;
            int i1 = Math.min(i0 + 1, srcFrames - 1);
            double frac = srcPos - i0;

            short l0 = (srcCh >= 1) ? src[i0 * srcCh] : 0;
            short r0 = (srcCh >= 2) ? src[i0 * srcCh + 1] : l0;
            short l1 = (srcCh >= 1) ? src[i1 * srcCh] : 0;
            short r1 = (srcCh >= 2) ? src[i1 * srcCh + 1] : l1;

            out[i * 2]     = (short) (l0 + frac * (l1 - l0));
            out[i * 2 + 1] = (short) (r0 + frac * (r1 - r0));
        }
        return out;
    }

    /* ---------- EXPORT ---------- */



    private void exportWav() {
        if (lastNpzPath == null || !new File(lastNpzPath).exists()) {
            status.setText("No CTT file to reconstruct (record first)");
            return;
        }
        status.setText("Reconstructing WAV from CTT file ...");

        final String npzPath = lastNpzPath;

        new Thread(() -> {
            try {
                CTTNpzReader.Loaded L = CTTNpzReader.read(npzPath);
                CTTEngine.Result r = L.result;
                if (r == null || r.realCh0 == null) {
                    runOnUiThread(() -> status.setText("NPZ read failed"));
                    return;
                }
                if (r.nFrames == 0 || r.freqBins == 0) {
                    runOnUiThread(() -> status.setText("Bad NPZ shape"));
                    return;
                }

                int sr = recordedSampleRate;
                if (L.metadata != null) {
                    // crude JSON number extraction (sample_rate)
                    int idx = L.metadata.indexOf("\"sample_rate\":");
                    if (idx >= 0) {
                        int s2 = idx + 14;
                        int e2 = s2;
                        while (e2 < L.metadata.length() &&
                               (Character.isDigit(L.metadata.charAt(e2))))
                            e2++;
                        try { sr = Integer.parseInt(L.metadata.substring(s2, e2)); } catch (Exception ignored) {}
                    }
                }

                float[] mono = CTTEngine.decode(r, true, sr);
                if (mono == null || mono.length == 0) {
                    runOnUiThread(() -> status.setText("Decode returned empty"));
                    return;
                }
                short[] pcm = CTTEngine.monoToStereoPcm16(mono);

                String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                File dir = new File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, "ctt_recon_" + ts + ".wav");

                FileOutputStream fos = new FileOutputStream(out);
                int dataLen = pcm.length * 2;
                int byteRate = sr * 2 * 2;
                short blockAlign = (short) (2 * 2);

                ByteBuffer hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
                hdr.put("RIFF".getBytes());
                hdr.putInt(36 + dataLen);
                hdr.put("WAVE".getBytes());
                hdr.put("fmt ".getBytes());
                hdr.putInt(16);
                hdr.putShort((short) 1);
                hdr.putShort((short) 2);
                hdr.putInt(sr);
                hdr.putInt(byteRate);
                hdr.putShort(blockAlign);
                hdr.putShort((short) 16);
                hdr.put("data".getBytes());
                hdr.putInt(dataLen);
                fos.write(hdr.array());

                ByteBuffer pc = ByteBuffer.allocate(dataLen).order(ByteOrder.LITTLE_ENDIAN);
                for (short s : pcm) pc.putShort(s);
                fos.write(pc.array());
                fos.close();

                runOnUiThread(() -> {
                    Toast.makeText(this, "Saved " + out.getName(), Toast.LENGTH_LONG).show();
                    status.setText("SAVED ctt_recon  |  " + out.getAbsolutePath());
                });
            } catch (Throwable t) {
                Log.e(TAG, "wav recon err", t);
                runOnUiThread(() -> status.setText("WAV reconstruction failed: " + t.getMessage()));
            }
        }).start();
    }



    /* ---------- SHARE ---------- */

    private void shareRecording() {
        if (lastNpzPath == null || !new File(lastNpzPath).exists()) {
            status.setText("Nothing to share yet");
            return;
        }
        File f = new File(lastNpzPath);
        try {
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                this, getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/octet-stream");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.putExtra(Intent.EXTRA_SUBJECT, f.getName());
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Share CTT recording"));
        } catch (Throwable t) {
            Log.e(TAG, "share err", t);
            status.setText("Share failed: " + t.getMessage());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        recording = false;
        playing = false;
    }
}

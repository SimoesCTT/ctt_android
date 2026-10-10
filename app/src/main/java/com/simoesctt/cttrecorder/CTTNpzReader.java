package com.simoesctt.cttrecorder;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Reads the CTT .npz file back into a CTTEngine.Result.
 * Matches the format written by CTTNpzWriter and the C / Python versions.
 */
public final class CTTNpzReader {

    public static class Loaded {
        public CTTEngine.Result result = new CTTEngine.Result();
        public String metadata = null;
    }

    public static Loaded read(String path) throws IOException {
        Map<String, Object> arrays = new HashMap<>();
        String metadata = null;

        try (FileInputStream fis = new FileInputStream(path);
             ZipInputStream zis = new ZipInputStream(fis)) {

            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = zis.read(buf)) > 0) baos.write(buf, 0, n);
                byte[] data = baos.toByteArray();

                String name = entry.getName();
                if (name.equals("metadata.npy")) {
                    metadata = parseNpyUnicode(data);
                } else {
                    Object arr = parseNpyF32(data);
                    if (arr != null) arrays.put(name, arr);
                }
            }
        }

        Loaded L = new Loaded();
        L.metadata = metadata;
        CTTEngine.Result r = L.result;

        r.realCh0 = get2DAs1D(arrays, "real_ch0.npy");
        r.imagCh0 = get2DAs1D(arrays, "imag_ch0.npy");
        r.realCh1 = get2DAs1D(arrays, "real_ch1.npy");
        r.imagCh1 = get2DAs1D(arrays, "imag_ch1.npy");
        r.freqs   = get1D(arrays, "freqs.npy");
        r.times   = get1D(arrays, "times.npy");

        // Derive shape
        if (r.realCh0 != null && r.freqs != null && r.times != null) {
            r.freqBins = r.freqs.length;
            r.nFrames = r.times.length;
        }

        // Projections (optional — may be absent in legacy)
        r.projEnergy0 = get1D(arrays, "proj_energy_ch0.npy");
        r.projEnergy1 = get1D(arrays, "proj_energy_ch1.npy");
        r.projFreqs0  = get1D(arrays, "proj_freqs_ch0.npy");
        r.projFreqs1  = get1D(arrays, "proj_freqs_ch1.npy");
        r.projZeros   = get1D(arrays, "proj_zeros_ch0.npy");

        return L;
    }

    // ---------- .npy parsing ----------

    private static Object parseNpyF32(byte[] npy) {
        // header: 6 magic + 2 ver + 2 hlen + header + data
        if (npy.length < 10) return null;
        if (npy[0] != (byte)0x93 || npy[1] != 'N') return null;
        int hlen = (npy[8] & 0xFF) | ((npy[9] & 0xFF) << 8);
        String header = new String(npy, 10, hlen,
            java.nio.charset.StandardCharsets.US_ASCII);

        boolean isF16 = header.contains("'<f2'");
        boolean isF32 = header.contains("'<f4'");

        int shapeStart = header.indexOf("'shape': (");
        int shapeEnd = header.indexOf(")", shapeStart);
        String shapeStr = header.substring(shapeStart + 10, shapeEnd).trim();
        // remove trailing comma
        if (shapeStr.endsWith(",")) shapeStr = shapeStr.substring(0, shapeStr.length() - 1);
        List<Integer> shape = new ArrayList<>();
        if (!shapeStr.isEmpty()) {
            for (String s : shapeStr.split(",")) shape.add(Integer.parseInt(s.trim()));
        }

        int dataOffset = 10 + hlen;
        int total = 1;
        for (int d : shape) total *= d;

        float[] out = new float[total];

        if (isF32) {
            ByteBuffer bb = ByteBuffer.wrap(npy, dataOffset, total * 4)
                                     .order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < total; ++i) out[i] = bb.getFloat();
        } else if (isF16) {
            ByteBuffer bb = ByteBuffer.wrap(npy, dataOffset, total * 2)
                                     .order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < total; ++i) out[i] = halfToFloat(bb.getShort());
        } else {
            return null;
        }

        return new Object[]{out, shape};
    }

    private static String parseNpyUnicode(byte[] npy) {
        if (npy.length < 10) return "";
        int hlen = (npy[8] & 0xFF) | ((npy[9] & 0xFF) << 8);
        String header = new String(npy, 10, hlen,
            java.nio.charset.StandardCharsets.US_ASCII);

        int shapeStart = header.indexOf("'shape': (");
        int shapeEnd = header.indexOf(")", shapeStart);
        String shapeStr = header.substring(shapeStart + 10, shapeEnd).trim();
        if (shapeStr.endsWith(",")) shapeStr = shapeStr.substring(0, shapeStr.length() - 1);
        int nChars = shapeStr.isEmpty() ? 0 : Integer.parseInt(shapeStr);

        int dataOffset = 10 + hlen;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nChars; ++i) {
            int idx = dataOffset + i * 4;
            if (idx + 3 >= npy.length) break;
            int cp = (npy[idx] & 0xFF)
                   | ((npy[idx+1] & 0xFF) << 8)
                   | ((npy[idx+2] & 0xFF) << 16)
                   | ((npy[idx+3] & 0xFF) << 24);
            sb.appendCodePoint(cp);
        }
        return sb.toString();
    }

    private static float[] get1D(Map<String, Object> arrays, String name) {
        Object o = arrays.get(name);
        if (o == null) return null;
        return (float[]) ((Object[]) o)[0];
    }

    private static float[] get2DAs1D(Map<String, Object> arrays, String name) {
        return get1D(arrays, name);
    }

    private static float halfToFloat(short h) {
        int sign = (h >> 15) & 1;
        int exp = (h >> 10) & 0x1F;
        int mant = h & 0x3FF;
        int f32;
        if (exp == 0) f32 = sign << 31;
        else if (exp == 31) f32 = (sign << 31) | (0xFF << 23);
        else f32 = (sign << 31) | ((exp - 15 + 127) << 23) | (mant << 13);
        return Float.intBitsToFloat(f32);
    }

    private CTTNpzReader() {}
}

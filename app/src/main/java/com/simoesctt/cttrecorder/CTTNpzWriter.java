package com.simoesctt.cttrecorder;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Pure-Java writer for the CTT .npz format.
 * NPZ = ZIP of .npy members, all float32 little-endian.
 */
public final class CTTNpzWriter {

    public static void write(String path,
                             float[] realCh0, float[] imagCh0,
                             float[] realCh1, float[] imagCh1,
                             int freqBins, int nFrames,
                             float[] freqs, float[] times,
                             float[] projEnergy0, float[] projEnergy1,
                             float[] projFreqs0, float[] projFreqs1,
                             float[] projZeros,
                             float[] projBinMag0, float[] projBinMag1,
                             float[] projBinPhase0, float[] projBinPhase1,
                             float[] projTimeEnergy0, float[] projTimeEnergy1,
                             int nProjFrames,
                             String metadataJson) throws IOException {

        try (FileOutputStream fos = new FileOutputStream(path);
             ZipOutputStream zos = new ZipOutputStream(fos)) {

            // STFT: shape [freqBins, nFrames], float32
            addNpy2D(zos, "real_ch0.npy", realCh0, freqBins, nFrames);
            addNpy2D(zos, "imag_ch0.npy", imagCh0, freqBins, nFrames);
            addNpy2D(zos, "real_ch1.npy", realCh1, freqBins, nFrames);
            addNpy2D(zos, "imag_ch1.npy", imagCh1, freqBins, nFrames);

            // freqs, times: shape [N]
            addNpy1D(zos, "freqs.npy", freqs);
            addNpy1D(zos, "times.npy", times);

            // projections: energy/freqs/zeros are 1D length 24
            addNpy1D(zos, "proj_energy_ch0.npy", projEnergy0);
            addNpy1D(zos, "proj_energy_ch1.npy", projEnergy1);
            addNpy1D(zos, "proj_freqs_ch0.npy", projFreqs0);
            addNpy1D(zos, "proj_freqs_ch1.npy", projFreqs1);
            addNpy1D(zos, "proj_zeros_ch0.npy", projZeros);
            addNpy1D(zos, "proj_zeros_ch1.npy", projZeros);

            // 2D per-zero arrays: binmag, binphase, timeenergy
            // Shape: [N_ZEROS][nFrames] for binmag/binphase
            // Shape: [N_ZEROS][nProjFrames] for timeenergy
            addNpy2D(zos, "proj_binmag_ch0.npy",   projBinMag0,    CTTConstants.N_ZEROS, nFrames);
            addNpy2D(zos, "proj_binmag_ch1.npy",   projBinMag1,    CTTConstants.N_ZEROS, nFrames);
            addNpy2D(zos, "proj_binphase_ch0.npy", projBinPhase0,  CTTConstants.N_ZEROS, nFrames);
            addNpy2D(zos, "proj_binphase_ch1.npy", projBinPhase1,  CTTConstants.N_ZEROS, nFrames);
            addNpy2D(zos, "proj_timeenergy_ch0.npy", projTimeEnergy0, CTTConstants.N_ZEROS, nProjFrames);
            addNpy2D(zos, "proj_timeenergy_ch1.npy", projTimeEnergy1, CTTConstants.N_ZEROS, nProjFrames);

            // metadata: JSON as UTF-32LE string
            addNpyUnicode(zos, "metadata.npy", metadataJson);
        }
    }

    // ---------- .npy writer helpers ----------

    private static void writeNpyHeader(ByteArrayOutputStream bo,
                                       String descr, int[] shape) {
        StringBuilder hdr = new StringBuilder();
        hdr.append("{'descr': '").append(descr)
           .append("', 'fortran_order': False, 'shape': (");
        for (int s : shape) hdr.append(s).append(",");
        hdr.append("), }");

        byte[] hdrBytes = hdr.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        int base = 10;   // magic(6) + version(2) + hlen(2)
        int total = base + hdrBytes.length;
        int padded = ((total + 15) / 16) * 16 - base;
        if (padded < hdrBytes.length + 1) padded = hdrBytes.length + 1;

        try {
            bo.write(new byte[]{(byte)0x93, 'N', 'U', 'M', 'P', 'Y'});
            bo.write(new byte[]{0x01, 0x00});
            bo.write((byte)(padded & 0xFF));
            bo.write((byte)((padded >> 8) & 0xFF));
            bo.write(hdrBytes);
            for (int i = hdrBytes.length; i < padded - 1; ++i) bo.write(' ');
            bo.write('\n');
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void addNpyEntry(ZipOutputStream zos, String name, byte[] npyBytes)
            throws IOException {
        ZipEntry e = new ZipEntry(name);
        zos.putNextEntry(e);
        zos.write(npyBytes);
        zos.closeEntry();
    }

    private static void addNpy1D(ZipOutputStream zos, String name, float[] data)
            throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        writeNpyHeader(bo, "<f4", new int[]{data.length});
        ByteBuffer bb = ByteBuffer.allocate(data.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float v : data) bb.putFloat(v);
        bo.write(bb.array());
        addNpyEntry(zos, name, bo.toByteArray());
    }

    private static void addNpy2D(ZipOutputStream zos, String name,
                                 float[] data, int rows, int cols) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        writeNpyHeader(bo, "<f4", new int[]{rows, cols});
        int n = rows * cols;
        ByteBuffer bb = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < n; ++i) bb.putFloat(data[i]);
        bo.write(bb.array());
        addNpyEntry(zos, name, bo.toByteArray());
    }

    private static void addNpyUnicode(ZipOutputStream zos, String name, String s)
            throws IOException {
        byte[] utf8 = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        String descr = "<U" + utf8.length;
        writeNpyHeader(bo, descr, new int[]{utf8.length});
        // UCS-4 little-endian
        ByteBuffer bb = ByteBuffer.allocate(utf8.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (byte b : utf8) bb.putInt(b & 0xFF);
        bo.write(bb.array());
        addNpyEntry(zos, name, bo.toByteArray());
    }

    private CTTNpzWriter() {}
}

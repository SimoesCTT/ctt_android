package com.simoesctt.cttrecorder;

public final class CTTConstants {
    public static final double PHI = (1.0 + Math.sqrt(5.0)) / 2.0;
    public static final double ALPHA_RH = Math.log(PHI) / (2.0 * Math.PI);
    public static final double TAU_W = 11e-9;

    public static final int SAMPLE_RATE = 48000;
    public static final int FFT_SIZE = 2048;
    public static final int HOP_SIZE = FFT_SIZE / 4;
    public static final int N_ZEROS = 24;
    public static final double F_MIN = 30.0;
    public static final double F_MAX = 20000.0;

    public static final double[] RIEMANN_ZEROS_24 = {
        14.134725, 21.022040, 25.010858, 30.424876, 32.935062,
        37.586178, 40.918719, 48.005151, 49.773832, 52.970321,
        56.446248, 59.347044, 60.831779, 65.112544, 67.079811,
        69.546402, 72.067158, 75.704691, 77.144840, 79.337375,
        82.910381, 84.735493, 86.970000, 87.425275
    };

    public static final double[] SCALED_ZEROS;

    static {
        SCALED_ZEROS = new double[N_ZEROS];
        double zmax = RIEMANN_ZEROS_24[N_ZEROS - 1];
        double ratio = F_MAX / F_MIN;
        for (int i = 0; i < N_ZEROS; ++i) {
            SCALED_ZEROS[i] = F_MIN * Math.pow(ratio, RIEMANN_ZEROS_24[i] / zmax);
        }
    }

    private CTTConstants() {}
}

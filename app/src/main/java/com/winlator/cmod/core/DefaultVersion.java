package com.winlator.cmod.core;

public abstract class DefaultVersion {
    public static final String BOX64 = "0.4.5";
    public static final String WOWBOX64 = "0.4.4";
    /** WoWBox64 with wowbox64-patches/, only in APKs whose build produced it. Never the default. */
    public static final String WOWBOX64_VN = "0.4.5-vn";
    public static final String FEXCORE = "2611";
    public static final String WRAPPER = "System";
    public static final String WRAPPER_ADRENO = "turnip27.0.0";
    public static final String DXVK = GPUInformation.getSystemRenderer().contains("Mali") ? "1.10.3" : "2.3.1";
    public static final String D8VK = "1.0";
    /** DXVK 2.3.1 with our backports and the d3d8 of 2.4.1 (.github/scripts/build-dxvk-vn.sh), built in CI. */
    public static final String DXVK_VN = "2.3.1-vn";
    public static final String VKD3D = "None";
}

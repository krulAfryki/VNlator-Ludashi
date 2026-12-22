package com.winlator.cmod.winhandler;

/**
 * Size limits of the UDP packets sent to the guest winhandler.exe (cpp/winlator/winhandler.c receives at most
 * {@link #SIZE} bytes). Every packet with variable-length data must be checked before it is built.
 */
final class WinHandlerPackets {
    static final int SIZE = 64;
    /** code, payload length, file name length, parameters length */
    static final int EXEC_HEADER = 13;
    /** code, name length */
    static final int KILL_HEADER = 5;
    /** code, payload length, pid, mask, name length byte */
    static final int AFFINITY_HEADER = 14;
    /** code, name length, window handle (after the name) */
    static final int BRING_TO_FRONT_OVERHEAD = 13;

    private WinHandlerPackets() {}

    static boolean fits(int overhead, int... lengths) {
        long total = overhead;
        for (int length : lengths) total += length;
        return total <= SIZE;
    }
}

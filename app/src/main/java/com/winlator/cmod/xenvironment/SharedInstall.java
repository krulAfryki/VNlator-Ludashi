package com.winlator.cmod.xenvironment;

/**
 * One installation at a time, however often the screen that asks for it is created again: a second request only
 * takes over as the listener of the one already running. Use on the UI thread.
 */
final class SharedInstall {
    private boolean running;
    private int progress;
    private ImageFsInstaller.InstallationProgressListener listener;

    /** True when the caller has to do the installation; false when it is already running. */
    boolean start(ImageFsInstaller.InstallationProgressListener newListener) {
        listener = newListener;
        if (!running) {
            running = true;
            progress = 0;
            return true;
        }
        if (listener != null) listener.onProgress(progress);
        return false;
    }

    void progress(int value) {
        progress = value;
        if (listener != null) listener.onProgress(value);
    }

    void finish(boolean success) {
        ImageFsInstaller.InstallationProgressListener last = listener;
        listener = null;
        running = false;
        if (last == null) return;
        if (success) last.onProgress(100);
        last.onFinished(success);
    }
}

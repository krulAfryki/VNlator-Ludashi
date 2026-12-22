package com.winlator.cmod.midi;

import android.util.Log;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import cn.sherlock.com.sun.media.sound.SF2Soundbank;
import cn.sherlock.com.sun.media.sound.SoftSynthesizer;
import jp.kshoji.javax.sound.midi.Receiver;
import jp.kshoji.javax.sound.midi.ShortMessage;

public class MidiHandler {
    private static final String TAG = "MidiHandler";
    private DatagramSocket socket;
    private boolean running = false;
    private static final short SERVER_PORT = 7942;
    private static final short CLIENT_PORT = 7941;
    private static final int BUF_SIZE = 9;
    private final ByteBuffer receiveData = ByteBuffer.allocate(BUF_SIZE).order(ByteOrder.LITTLE_ENDIAN);
    private final DatagramPacket receivePacket = new DatagramPacket(receiveData.array(), BUF_SIZE);
    private SoftSynthesizer synth;
    private Receiver recv;
    private SF2Soundbank sf2SoundBank;
    private long lastMidiMsgTime = 0;
    private ShortMessage message = new ShortMessage();
    private ScheduledExecutorService scheduler;
    /** No held chord in music is this long without any other event. */
    private static final long STUCK_AFTER = 15000;
    /** Requests, the stuck-note check and pause() run on different threads. */
    private final Object lock = new Object();

    public void setSoundBank(SF2Soundbank soundBank) {
        clearRecv();
        clearSynth();
        this.sf2SoundBank = soundBank;
    }

    public void start() {
        running = true;
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                socket = new DatagramSocket(null);
                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress((InetAddress) null, SERVER_PORT));

                while (running) {
                    socket.receive(receivePacket);
                    receiveData.rewind();
                    synchronized (lock) { handleRequest(receiveData); }
                }
            } catch (IOException e) {
            }
        });
    }

    public void stop() {
        running = false;

        if (socket != null) {
            socket.close();
            socket = null;
        }

        clearRecv();
        clearSynth();

        if (scheduler != null) {
            scheduler.shutdown();
            scheduler = null;
        }
    }

    private void handleRequest(ByteBuffer received) {
        byte requestCode = received.get();
        switch (requestCode) {
            case RequestCodes.MIDI_SHORT:
                if (recv != null) {
                    try {
                        lastMidiMsgTime = System.currentTimeMillis();
                        int status = received.get() & 0xff, data1 = received.get() & 0xff, data2 = received.get() & 0xff;
                        sendShort(status, data1, data2);
                    } catch (Exception e) {}
                }
                break;
            case RequestCodes.MIDI_LONG:
                // FIXME: not implemented.
                break;
            case RequestCodes.MIDI_PREPARE:
                // stub
                break;
            case RequestCodes.MIDI_UNPREPARE:
                // stub
                break;
            case RequestCodes.MIDI_OPEN:
                if (synth == null || recv == null) {
                    clearRecv();
                    clearSynth();
                    prepareSynthAndRecv();
                    startStuckNoteCheck();
                }
                break;
            case RequestCodes.MIDI_CLOSE:
                clearRecv();
                clearSynth();
                if (scheduler != null)
                    scheduler.shutdown();
                break;
            case RequestCodes.MIDI_RESET:
                silenceAll();
                break;
        }
    }

    private void clearRecv() {
        if (recv != null) {
            recv.close();
            recv = null;
        }
    }

    private void clearSynth() {
        if (synth != null) {
            synth.close();
            synth = null;
        }
    }

    private void prepareSynthAndRecv() {
        try {
            synth = new SoftSynthesizer();
            synth.open();
            synth.loadAllInstruments(sf2SoundBank);
            recv = synth.getReceiver();
        } catch (Exception e) {
            clearRecv();
            clearSynth();
        }
    }

    /** Notes that are sounding, per channel: this synth ignores "all notes off", so they are stopped one by one. */
    private final boolean[][] sounding = new boolean[16][128];

    private void sendShort(int status, int data1, int data2) throws Exception {
        int channel = status & 0x0f, command = status & 0xf0;
        if (command == ShortMessage.NOTE_ON || command == ShortMessage.NOTE_OFF)
            sounding[channel][data1 & 0x7f] = command == ShortMessage.NOTE_ON && data2 != 0;
        message.setMessage(status, data1, data2);
        recv.send(message, -1);
        // 120 all sound off, 121 reset controllers, 123-127 all notes off (also part of the channel mode messages).
        if (command == ShortMessage.CONTROL_CHANGE && (data1 == 120 || data1 >= 123)) silence(channel);
    }

    private void silence(int channel) {
        if (recv == null) return;
        try {
            message.setMessage(ShortMessage.CONTROL_CHANGE, channel, 64, 0); // sustain pedal up
            recv.send(message, -1);
            for (int note = 0; note < 128; note++) {
                if (!sounding[channel][note]) continue;
                sounding[channel][note] = false;
                message.setMessage(ShortMessage.NOTE_OFF, channel, note, 0);
                recv.send(message, -1);
            }
        } catch (Exception e) {
            Log.w(TAG, "silence", e);
        }
    }

    private void silenceAll() {
        for (int channel = 0; channel < 16; channel++) silence(channel);
    }

    /** A paused game sends no "note off": without this its last chord would sound until it resumes. */
    private void startStuckNoteCheck() {
        if (scheduler != null) scheduler.shutdown();
        scheduler = Executors.newScheduledThreadPool(1);
        scheduler.scheduleWithFixedDelay(() -> {
            synchronized (lock) {
                if (lastMidiMsgTime != 0 && System.currentTimeMillis() - lastMidiMsgTime > STUCK_AFTER) {
                    lastMidiMsgTime = 0;
                    silenceAll();
                }
            }
        }, STUCK_AFTER, 1000, TimeUnit.MILLISECONDS);
    }

    /** The game was paused (app in the background). */
    public void pause() {
        synchronized (lock) { silenceAll(); }
    }
}

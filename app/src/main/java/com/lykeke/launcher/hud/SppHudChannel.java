package com.lykeke.launcher.hud;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.OutputStream;
import java.util.UUID;

/**
 * 蓝牙 SPP 版 HUD 通道。
 *
 * <p>HUD 屏在车机时代基本都走经典蓝牙 SPP（RFCOMM），带宽够传 JPEG，
 * 而且 API 19 完全支持，不像 BLE 那样一帧只有 20 字节。
 *
 * <p>注意 {@code createRfcommSocketToServiceRecord} 和 {@code connect} 都是阻塞调用，
 * 必须放在工作线程里跑，不能碰主线程。
 */
public class SppHudChannel implements HudChannel {

    private static final String TAG = "SppHudChannel";

    /** SPP 标准服务 UUID，HUD 端一般注册的就是这个。 */
    public static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    /** 经典蓝牙一帧没有 MTU 概念，按 1 KB 分帧，协议栈会自己拆包。 */
    private static final int FRAME_BYTES = 1024;

    private final Handler main = new Handler(Looper.getMainLooper());

    private volatile State state = State.IDLE;
    private Listener listener;
    private BluetoothSocket socket;
    private OutputStream out;

    @Override
    public void connect(String address, final Listener l) {
        this.listener = l;
        emit(State.CONNECTING, "正在连接 " + BleHudChannel.shortAddr(address));

        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            emit(State.UNAVAILABLE, "蓝牙适配器为空");
            return;
        }
        if (!adapter.isEnabled()) {
            emit(State.UNAVAILABLE, "蓝牙未开启");
            return;
        }

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                doConnect(address);
            }
        }, "spp-connect");
        t.setDaemon(true);
        t.start();
    }

    @SuppressLint("MissingPermission")
    private void doConnect(String address) {
        BluetoothSocket s = null;
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            BluetoothDevice dev = adapter.getRemoteDevice(address);
            s = dev.createRfcommSocketToServiceRecord(SPP_UUID);
            // 配对中的设备会卡在 discover 带状，先取消掉再连
            try {
                adapter.cancelDiscovery();
            } catch (SecurityException ignored) {
                // 忽略
            }
            s.connect();
            socket = s;
            out = s.getOutputStream();
            emit(State.READY, "SPP 已连接");
        } catch (java.io.IOException e) {
            closeQuietly(s);
            emit(State.FAILED, "SPP 连接失败: " + e.getMessage());
        } catch (SecurityException e) {
            closeQuietly(s);
            emit(State.UNAVAILABLE, "缺少蓝牙权限: " + e.getMessage());
        } catch (IllegalArgumentException e) {
            closeQuietly(s);
            emit(State.FAILED, "设备地址不合法: " + BleHudChannel.shortAddr(address));
        }
    }

    @Override
    public int send(byte[] data) throws Exception {
        if (state != State.READY || out == null) {
            throw new IllegalStateException("SPP 通道未就绪");
        }
        byte[][] frames = Chunker.split(data, FRAME_BYTES);
        byte[] buf = new byte[4096];
        for (byte[] f : frames) {
            int off = 0;
            while (off < f.length) {
                int n = Math.min(buf.length, f.length - off);
                out.write(f, off, n);
                off += n;
            }
            out.flush();
        }
        return frames.length;
    }

    @Override
    public int mtu() {
        return FRAME_BYTES;
    }

    @Override
    public State state() {
        return state;
    }

    @Override
    public void disconnect() {
        close();
    }

    @Override
    public void close() {
        closeQuietly(socket);
        socket = null;
        out = null;
        if (state == State.READY || state == State.CONNECTING) {
            state = State.IDLE;
        }
    }

    private void closeQuietly(BluetoothSocket s) {
        if (s == null) {
            return;
        }
        try {
            s.close();
        } catch (java.io.IOException ignored) {
            // 忽略关闭异常
        }
    }

    private void emit(State st, final String detail) {
        state = st;
        Log.i(TAG, st + " " + detail);
        if (listener != null) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    HudChannel.Listener l = listener;
                    if (l != null) {
                        l.onState(st, detail);
                    }
                }
            });
        }
    }
}
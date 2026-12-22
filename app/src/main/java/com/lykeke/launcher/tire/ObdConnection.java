package com.lykeke.launcher.tire;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import com.lykeke.launcher.log.AppLog;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/**
 * ELM327 OBD 蓝牙 SPP 连接（平台层，照 {@code hud/SppHudChannel} 的范式实现）。
 *
 * <p>为什么走经典蓝牙 SPP：车机上的 OBD 适配器（ELM327 及其克隆）基本都是
 * 蓝牙串口透传，API 19 原生支持，不像 BLE 那样一帧只有 20 字节。
 *
 * <p>协议框架：命令以 {@code \r} 结尾；适配器回 {@code OK} / 数据行，
 * 一律以 {@code >} 提示符结束。所以读响应只认提示符，不认固定长度。
 *
 * <p>线程：{@link #open} / {@link #request} 都是阻塞调用（连接最长 {@code timeoutMs}，
 * 读响应最长 {@code timeoutMs}），必须在工作线程上跑，不能碰主线程。
 * 连接超时用看门狗线程在到点时关 socket 打断阻塞的 connect —— API 19 的
 * {@code BluetoothSocket} 没有超时参数。
 *
 * <p>权限：不做 {@code Build.VERSION.SDK_INT} 判定。API 19 的蓝牙权限是安装时授予，
 * API 31+ 换成运行时 {@code BLUETOOTH_CONNECT}；两种情况由系统抛
 * {@link SecurityException} 或让 connect 失败，本类统一翻成人话放进 {@link #lastError()}。
 *
 * <p>链路抽象见 {@link ObdLink}。
 */
public final class ObdConnection implements ObdLink {

    private static final String TAG = "ObdConnection";

    /** SPP 标准服务 UUID，ELM327 适配器注册的就是这个。 */
    public static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    /** 读响应时的轮询间隔：没有数据就小睡一下，别把自己烧成忙等。 */
    private static final long POLL_SLEEP_MS = 20L;

    /** 单次响应最大字符数，防止适配器刷屏把内存吃满。 */
    private static final int MAX_RESPONSE_CHARS = 4096;

    /** 命令结束符。 */
    private static final byte CR = 0x0D;

    /** 提示符，ELM327 用它表示「这一条回完了」。 */
    private static final char PROMPT = '>';


    private volatile BluetoothSocket socket;
    private volatile InputStream in;
    private volatile OutputStream out;
    private volatile String lastError;

    /** 建立连接（阻塞）。 */
    @SuppressLint("MissingPermission")
    @Override
    public boolean open(String address, long timeoutMs) {
        close();
        lastError = null;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            return fail("本机没有蓝牙适配器");
        }
        if (!adapter.isEnabled()) {
            return fail("蓝牙未开启，请先打开车机蓝牙");
        }
        if (address == null || !BluetoothAdapter.checkBluetoothAddress(address)) {
            return fail("OBD 蓝牙地址不合法：" + address);
        }
        try {
            return connectSocket(adapter, address, timeoutMs);
        } catch (IllegalArgumentException e) {
            return fail("OBD 蓝牙地址不合法：" + address);
        } catch (SecurityException e) {
            return fail("缺少蓝牙权限，请在系统设置里给本应用授权");
        } catch (IOException e) {
            return fail("OBD 连接失败：" + messageOf(e));
        }
    }

    /** 建 socket 并连接；connect 是阻塞的，用看门狗线程兜超时。 */
    private boolean connectSocket(BluetoothAdapter adapter, String address, long timeoutMs)
            throws IOException {
        BluetoothDevice device = adapter.getRemoteDevice(address);
        BluetoothSocket candidate;
        try {
            candidate = device.createRfcommSocketToServiceRecord(SPP_UUID);
        } catch (SecurityException e) {
            return fail("缺少蓝牙权限，请在系统设置里给本应用授权");
        }
        try {
            adapter.cancelDiscovery();
        } catch (SecurityException e) {
            // 关扫描只是省点时间，失败了也照样往下连
            AppLog.w(TAG, "取消蓝牙扫描被拒：" + e.getMessage());
        }
        startConnectWatchdog(candidate, timeoutMs);
        try {
            candidate.connect();
        } catch (SecurityException e) {
            closeQuietly(candidate);
            return fail("缺少蓝牙权限，请在系统设置里给本应用授权");
        }
        socket = candidate;
        in = candidate.getInputStream();
        out = candidate.getOutputStream();
        return true;
    }

    /** 到点还没连上就关 socket，把卡在 connect 里的线程捅出来。 */
    private void startConnectWatchdog(final BluetoothSocket candidate, final long timeoutMs) {
        Thread watchdog = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(timeoutMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (socket != candidate) {
                    closeQuietly(candidate);
                }
            }
        }, "obd-connect-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    @Override
    public String request(String command, long timeoutMs) {
        if (command == null || command.isEmpty()) {
            return "";
        }
        OutputStream output = out;
        InputStream input = in;
        if (output == null || input == null) {
            lastError = "OBD 未连接，无法发送命令";
            return "";
        }
        try {
            output.write(command.getBytes("US-ASCII"));
            output.write(CR);
            output.flush();
            return readUntilPrompt(input, timeoutMs);
        } catch (IOException e) {
            lastError = "OBD 通信中断：" + messageOf(e);
            close();
            return "";
        } catch (SecurityException e) {
            lastError = "缺少蓝牙权限，请在系统设置里给本应用授权";
            close();
            return "";
        }
    }

    /** 读到提示符 {@code >} 或超时为止。 */
    private String readUntilPrompt(InputStream input, long timeoutMs) throws IOException {
        StringBuilder sb = new StringBuilder();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline && sb.length() < MAX_RESPONSE_CHARS) {
            if (input.available() <= 0) {
                sleepBriefly();
                continue;
            }
            int b = input.read();
            if (b < 0 || b == PROMPT) {
                break;
            }
            sb.append((char) b);
        }
        return sb.toString();
    }

    private static void sleepBriefly() {
        try {
            Thread.sleep(POLL_SLEEP_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isOpen() {
        BluetoothSocket current = socket;
        return current != null && current.isConnected();
    }

    @Override
    public void close() {
        BluetoothSocket current = socket;
        socket = null;
        in = null;
        out = null;
        closeQuietly(current);
    }

    @Override
    public String lastError() {
        return lastError;
    }

    private boolean fail(String reason) {
        lastError = reason;
        close();
        return false;
    }

    private static void closeQuietly(BluetoothSocket target) {
        if (target == null) {
            return;
        }
        try {
            target.close();
        } catch (IOException ignored) {
            // 关闭异常没有补救动作
        }
    }

    private static String messageOf(Exception e) {
        String detail = e.getMessage();
        return detail == null ? e.getClass().getSimpleName() : detail;
    }
}

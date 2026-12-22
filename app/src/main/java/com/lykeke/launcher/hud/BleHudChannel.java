package com.lykeke.launcher.hud;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * BLE 版 HUD 通道。
 *
 * <p>为 API 19 写的，所以有两处必须绕开高版本 API：
 *
 * <ul>
 *   <li>扫描只能用已废弃的 {@link BluetoothAdapter#startLeScan}，
 *       {@code BluetoothLeScanner} 是 API 21 才有的；</li>
 *   <li>连接走 {@code connectGatt}，它 API 18 就有，参数个数随版本变，
 *       这里按 {@code Build.VERSION.SDK_INT} 挑对应的重载。</li>
 * </ul>
 *
 * <p>写入特征的选择：优先 {@code WRITE_NO_RESPONSE}（不回 ACK，快），
 * 没有再退到 {@code WRITE}。找不到可写特征就直接报失败 ——
 * 宁可让上层知道发不出去，也不要假装成功了。
 */
public class BleHudChannel implements HudChannel {

    private static final String TAG = "BleHudChannel";

    /** 超时：连不上或写不动都不要无限等。 */
    private static final long CONNECT_TIMEOUT_MS = 12_000L;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());

    private volatile State state = State.IDLE;
    private Listener listener;

    private BluetoothAdapter adapter;
    /** 记住启动扫描时用的回调，否则 {@code stopLeScan} 找不到对应会话。 */
    private BluetoothAdapter.LeScanCallback scanCallback;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeCh;
    private int currentMtu = Chunker.DEFAULT_MTU;

    public BleHudChannel(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    // ---------------- 扫描 ----------------

    /** 扫描结果回调。 */
    public interface ScanListener {
        void onDevice(BluetoothDevice device);

        void onFailed(String reason);
    }

    /**
     * 开始扫描蓝牙设备。
     *
     * <p>扫描是全量广播，谁都能扫到，因此这里只把结果交给上层决定要不要连，
     * 不做任何自动连接。
     */
    @SuppressWarnings("deprecation")
    public void startScan(final ScanListener cb) {
        adapter = resolveAdapter();
        if (adapter == null) {
            cb.onFailed("蓝牙不可用：适配器为空");
            return;
        }
        if (!adapter.isEnabled()) {
            cb.onFailed("蓝牙未开启");
            return;
        }
        if (!hasScanPermission()) {
            cb.onFailed("缺少 BLUETOOTH / BLUETOOTH_ADMIN 权限");
            return;
        }
        scanCallback = new BluetoothAdapter.LeScanCallback() {
            @Override
            public void onLeScan(BluetoothDevice device, int rssi, byte[] scanRecord) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onDevice(device);
                    }
                });
            }

            // 不加 @Override：SDK 桩类里 LeScanCallback 只声明了 onLeScan，
            // onScanFailed 是后来才加的默认方法。方法签名一致，
            // 高版本设备上框架仍会按签名派发到这里；4.4 上没有这个回调，
            // 那边扫描失败是静默的，由 startScan 的超时兜底。
            public void onScanFailed(int errorCode) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onFailed("扫描失败，错误码 " + errorCode);
                    }
                });
            }
        };
        try {
            adapter.startLeScan(scanCallback);
        } catch (SecurityException e) {
            scanCallback = null;
            cb.onFailed("蓝牙扫描被拒：" + e.getMessage());
        }
    }

    /** 停止扫描，可重复调用。 */
    @SuppressWarnings("deprecation")
    public void stopScan() {
        if (adapter != null && scanCallback != null) {
            try {
                adapter.stopLeScan(scanCallback);
            } catch (SecurityException ignored) {
                // 权限被回收时忽略
            }
            scanCallback = null;
        }
    }

    // ---------------- 连接 ----------------

    @SuppressLint("MissingPermission")
    @Override
    public void connect(String address, final Listener l) {
        this.listener = l;
        if (adapter == null) {
            adapter = resolveAdapter();
        }
        if (adapter == null) {
            emit(State.UNAVAILABLE, "蓝牙适配器为空");
            return;
        }
        if (!hasScanPermission()) {
            emit(State.UNAVAILABLE, "缺少蓝牙权限");
            return;
        }
        BluetoothDevice dev;
        try {
            dev = adapter.getRemoteDevice(address);
        } catch (IllegalArgumentException e) {
            emit(State.FAILED, "设备地址不合法: " + shortAddr(address));
            return;
        }

        emit(State.CONNECTING, "正在连接 " + shortAddr(address));
        currentMtu = Chunker.DEFAULT_MTU;
        try {
            // API 19 只有两参重载；高版本有带传输优先级的三参重载
            gatt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    ? dev.connectGatt(ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
                    : dev.connectGatt(ctx, false, gattCallback);
        } catch (SecurityException e) {
            emit(State.FAILED, "连接被拒绝: " + e.getMessage());
        }
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (state == State.CONNECTING) {
                    emit(State.FAILED, "连接超时");
                    close();
                }
            }
        }, CONNECT_TIMEOUT_MS);
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        @SuppressLint("MissingPermission")
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                try {
                    g.discoverServices();
                } catch (SecurityException e) {
                    emit(State.FAILED, "服务发现失败: " + e.getMessage());
                }
            } else {
                emit(State.FAILED, "连接断开，状态 " + newState);
                close();
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                emit(State.FAILED, "服务发现返回 " + status);
                close();
                return;
            }
            if (!pickWriteCharacteristic(g)) {
                emit(State.FAILED, "设备没有可写特征");
                close();
                return;
            }
            emit(State.READY, "已连接，MTU " + currentMtu);
        }
    };

    /**
     * 在所有服务里挑一个可写特征。
     *
     * <p>HUD 厂商没有公开统一的写入特征 UUID，所以按"能不能写"来挑，
     * 优先免响应写，其次普通写。
     */
    @SuppressLint("MissingPermission")
    private boolean pickWriteCharacteristic(BluetoothGatt g) {
        List<BluetoothGattService> services = g.getServices();
        if (services == null) {
            return false;
        }
        BluetoothGattCharacteristic fallback = null;
        for (BluetoothGattService svc : services) {
            List<BluetoothGattCharacteristic> chars = svc.getCharacteristics();
            if (chars == null) {
                continue;
            }
            for (BluetoothGattCharacteristic c : chars) {
                int p = c.getProperties();
                if ((p & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
                    writeCh = c;
                    return true;
                }
                if (fallback == null && (p & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
                    fallback = c;
                }
            }
        }
        if (fallback != null) {
            writeCh = fallback;
            return true;
        }
        return false;
    }

    // ---------------- 下发 ----------------

    // WrongConstant：API 33 起 writeCharacteristic 返回 BluetoothStatusCodes，
    // lint 只认 BluetoothStatusCodes.SUCCESS；此处刻意比较 GATT_SUCCESS（同为 0，
    // 低版本只有这一组常量），运行时正确，属静态分析认不出的常量等价，故方法内局部抑制。
    @SuppressWarnings("WrongConstant")
    @SuppressLint("MissingPermission")
    @Override
    public int send(byte[] data) {
        if (state != State.READY || gatt == null || writeCh == null) {
            throw new IllegalStateException("BLE 通道未就绪");
        }
        byte[][] frames = Chunker.split(data, currentMtu);
        for (byte[] f : frames) {
            writeCh.setValue(f);
            // 免响应写和普通写在这里是同一个调用，差别在于对端会不会回 ACK。
            // 返回值类型在 API 33 变过：之前是 boolean，之后是 int 状态码，
            // 所以只能按 SDK_INT 分开写，编译期两边的签名不一样。
            boolean queued;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                queued = gatt.writeCharacteristic(writeCh,
                        writeCh.getValue(), writeCh.getWriteType())
                        == BluetoothGatt.GATT_SUCCESS;
            } else {
                queued = gatt.writeCharacteristic(writeCh);
            }
            if (!queued) {
                throw new IllegalStateException("第 " + Chunker.seqOf(f) + " 帧写入被拒绝");
            }
            // 免响应写必须限速，否则 4.4 的协议栈缓冲区会直接丢包
            try {
                Thread.sleep(WRITE_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return frames.length;
    }

    /** 免响应写的帧间隔。20 字节一帧时 8ms 大约相当于 25 KB/s，够用且不压垮协议栈。 */
    private static final int WRITE_INTERVAL_MS = 8;

    @Override
    public int mtu() {
        return currentMtu;
    }

    @Override
    public State state() {
        return state;
    }

    @SuppressLint("MissingPermission")
    @Override
    public void disconnect() {
        close();
    }

    @Override
    @SuppressLint("MissingPermission")
    public void close() {
        if (gatt != null) {
            try {
                gatt.disconnect();
            } catch (SecurityException ignored) {
                // 忽略
            }
            try {
                gatt.close();
            } catch (SecurityException ignored) {
                // 忽略
            }
            gatt = null;
        }
        writeCh = null;
        if (state != State.UNAVAILABLE) {
            state = State.IDLE;
        }
    }

    // ---------------- 工具 ----------------

    private BluetoothAdapter resolveAdapter() {
        if (adapter != null) {
            return adapter;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
            return BluetoothAdapter.getDefaultAdapter();
        }
        return null;
    }

    // WrongConstant：此处刻意比较 0（== PackageManager.PERMISSION_GRANTED），
    // 运行时正确，lint 对 checkCallingOrSelfPermission 的返回常量识别不到字面量 0。
    @SuppressWarnings("WrongConstant")
    private boolean hasScanPermission() {
        return ctx.checkCallingOrSelfPermission("android.permission.BLUETOOTH") == 0;
    }

    private void emit(State s, String detail) {
        state = s;
        if (listener != null) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    HudChannel.Listener l = listener;
                    if (l != null) {
                        l.onState(s, detail);
                    }
                }
            });
        }
        Log.i(TAG, s + " " + detail);
    }

    /** 设备地址脱敏，只留后 6 位，界面上不做完整展示。 */
    public static String shortAddr(String address) {
        if (address == null || address.length() < 6) {
            return String.valueOf(address);
        }
        return "…" + address.substring(address.length() - 6);
    }

    /**
     * 已配对设备列表。
     *
     * <p>只列已配对的：4.4 上 BLE 设备名经常拿不到，靠广播名匹配太不可靠，
     * 而 HUD 一般是车机主动配过的那一台。
     */
    @SuppressLint("MissingPermission")
    public static List<BluetoothDevice> bondedDevices() {
        List<BluetoothDevice> out = new ArrayList<BluetoothDevice>();
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) {
            return out;
        }
        try {
            java.util.Set<BluetoothDevice> set = a.getBondedDevices();
            if (set != null) {
                out.addAll(set);
            }
        } catch (SecurityException ignored) {
            // 无权限时返回空列表
        }
        return out;
    }

    /** SPP 标准服务 UUID，用于在设备列表里标注"这台像 HUD"。 */
    public static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    /** 供上层做过滤用的候选服务 UUID 列表。 */
    public static List<ParcelUuid> candidateServices() {
        List<ParcelUuid> l = new ArrayList<ParcelUuid>();
        l.add(new ParcelUuid(SPP_UUID));
        return l;
    }
}
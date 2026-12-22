package com.lykeke.launcher.lan;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/**
 * 局域网口令取证页（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>它解决什么问题</b>：
 * 而口令按设计<b>只出现在车机屏幕上那个二维码里</b>——不进日志、不落盘、不发通知文本以外的任何地方。
 * 没有这个页，取证就只能靠手动抄屏幕上的地址，抄错一位就得到 403，验了个寂寞。
 *
 * <p><b>它不改变生产行为</b>：本页只调用生产同一个 {@link LanTransferServer}（真起
 * {@link LanTransferService}，走同一条 {@code start()} 与 {@code listenUrl()}），
 * 把服务自己算出来的地址原样显示出来。地址里的口令是服务生成的，不是本页编的。
 *
 * <p><b>它不落盘口令</b>：页面上显示、屏幕上一闪，进程退出即消失；本页不写任何文件、
 * 不写任何日志。取证用的截图在开发者机上，不进 APK。
 *
 * <p>启动：{@code adb shell am start -n com.lykeke.launcher/.lan.LanTokenProbeActivity}
 */
public class LanTokenProbeActivity extends Activity {

    /** 等服务的 {@code onCreate} 把 ServerSocket 起好再取地址；轮询间隔与总时长。 */
    private static final long POLL_MS = 250L;
    private static final long POLL_LIMIT_MS = 8000L;

    private TextView urlView;
    private TextView filesView;
    private long waited;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);
        root.setBackgroundColor(Color.parseColor("#0F1117"));

        root.addView(title("局域网口令取证（debug）"));
        urlView = body("正在启动服务…");
        root.addView(urlView);
        filesView = body("");
        root.addView(filesView);

        setContentView(root);
        LanTransferService.start(this);
        urlView.postDelayed(new Runnable() {
            @Override
            public void run() {
                poll();
            }
        }, POLL_MS);
    }

    /** 轮询到服务真正起来为止：地址还没算出来时显示「正在启动」，不显示半截地址。 */
    private void poll() {
        LanTransferService service = LanTransferService.running();
        if (service != null && service.isRunning() && !service.listenUrl().isEmpty()) {
            urlView.setText(service.listenUrl());
            filesView.setText("收件目录文件数：" + countFiles());
            return;
        }
        waited += POLL_MS;
        if (waited >= POLL_LIMIT_MS) {
            urlView.setText("服务没起来：" + (service == null ? "实例为空" : service.lastError()));
            return;
        }
        urlView.postDelayed(new Runnable() {
            @Override
            public void run() {
                poll();
            }
        }, POLL_MS);
    }

    /** 收件目录里当前有几个文件：curl 上传 / 删除之后靠它对账。 */
    private int countFiles() {
        File dir = LanTransferService.resolveStorageDir(this);
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) {
            return 0;
        }
        int n = 0;
        for (File f : files) {
            if (f.isFile() && !f.getName().endsWith(LanTransferServer.PART_SUFFIX)) {
                n++;
            }
        }
        return n;
    }

    private TextView title(String text) {
        TextView view = body(text);
        view.setTextColor(Color.parseColor("#F8FAFC"));
        view.setTextSize(18f);
        view.setPadding(0, 0, 0, 20);
        return view;
    }

    private TextView body(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.parseColor("#9AA0B4"));
        view.setTextSize(15f);
        view.setGravity(Gravity.START);
        view.setPadding(0, 8, 0, 8);
        return view;
    }
}

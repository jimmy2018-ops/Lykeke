package com.lykeke.launcher;

import android.os.Bundle;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.lykeke.launcher.net.Tls12;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import javax.net.ssl.HttpsURLConnection;

/**
 * TLS 1.2 专项探针（仅用于 API 19 真机/模拟器验证，不作为产品代码发布）。
 *
 * <p>Android 4.4 的 {@link javax.net.ssl.SSLSocketFactory#getDefaultProtocols()} 只返回
 * {@code [SSLv3, TLSv1]}，不含 TLS 1.2。本探针分别用「系统默认工厂」和
 * {@link Tls12#wrap(HttpsURLConnection)} 两条路径请求同一个 HTTPS 接口，
 * 直接对比结果，验证 Tls12 包装是否必要且有效。
 */
public class TlsProbeActivity extends AppCompatActivity {

    private static final String PROBE_URL =
            "https://api.open-meteo.com/v1/forecast?latitude=31.2&longitude=121.4"
                    + "&current=temperature_2m,weather_code&timezone=auto";

    private TextView tv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tv = new TextView(this);
        tv.setTextSize(14f);
        tv.setPadding(24, 24, 24, 24);
        setContentView(tv);

        final StringBuilder sb = new StringBuilder();
        sb.append("API = ").append(android.os.Build.VERSION.SDK_INT).append('\n');
        sb.append("Release = ").append(android.os.Build.VERSION.RELEASE).append('\n');
        sb.append("ABI = ").append(android.os.Build.CPU_ABI).append('\n');
        sb.append("URL = ").append(PROBE_URL).append('\n');
        sb.append("------------------------------\n");
        tv.setText(sb.toString());

        new Thread(new Runnable() {
            @Override
            public void run() {
                appendSystemDefaultProbe(sb);
                appendTls12Probe(sb);
                appendWorkaroundProbe(sb);
                appendCipherSuiteProbe(sb);
                appendDnsProbe(sb);
                appendLocalPlainProbe(sb);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        tv.setText(sb.toString());
                    }
                });
            }
        }).start();
    }

    /** [1] 系统默认工厂（不包装 Tls12）。 */
    private void appendSystemDefaultProbe(StringBuilder sb) {
        sb.append("[1] 系统默认工厂（不包装 Tls12）\n");
        append(runOnce(false));
    }

    /** [2] 包装 Tls12 后。 */
    private void appendTls12Probe(StringBuilder sb) {
        sb.append("\n[2] 包装 Tls12 后\n");
        append(runOnce(true));
    }

    /** [3] Tls12.needsWorkaround() 的判定结果。 */
    private void appendWorkaroundProbe(StringBuilder sb) {
        sb.append("\n[3] Tls12.needsWorkaround()\n");
        try {
            sb.append(String.valueOf(Tls12.needsWorkaround())).append('\n');
        } catch (Throwable t) {
            sb.append("失败: ").append(t).append('\n');
        }
    }

    /** [4] 默认 SSLSocketFactory 的套件数量。 */
    private void appendCipherSuiteProbe(StringBuilder sb) {
        sb.append("\n[4] 默认 SSLSocketFactory 的 enabled 协议\n");
        try {
            javax.net.ssl.SSLSocketFactory f =
                    (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
            sb.append("defaultCipherSuites 数量 = ")
                    .append(f.getDefaultCipherSuites() == null ? 0 : f.getDefaultCipherSuites().length)
                    .append('\n');
        } catch (Throwable t) {
            sb.append("失败: ").append(t).append('\n');
        }
    }

    /** [5] DNS 能否解析（区分「没网」与「TLS 错」）。 */
    private void appendDnsProbe(StringBuilder sb) {
        sb.append("\n[5] DNS 能否解析（区分「没网」与「TLS 错」）\n");
        try {
            java.net.InetAddress addr = java.net.InetAddress.getByName("api.open-meteo.com");
            sb.append("解析到: ").append(addr.getHostAddress()).append('\n');
        } catch (Throwable t) {
            sb.append("解析失败: ").append(t.getClass().getSimpleName())
                    .append(": ").append(t.getMessage()).append('\n');
        }
    }

    /** [6] 本机 HTTP（127.0.0.1，不经 TLS）。 */
    private void appendLocalPlainProbe(StringBuilder sb) {
        sb.append("\n[6] 本机 HTTP（127.0.0.1，不经 TLS）\n");
        sb.append(probePlain("http://127.0.0.1:18700/current.jpg")).append('\n');
    }

    private void append(final String line) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                tv.append(line + "\n");
            }
        });
    }

    /** @param useTls12 true 走 Tls12 包装，false 走系统默认工厂 */
    private String runOnce(boolean useTls12) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(PROBE_URL);
            if (useTls12) {
                javax.net.ssl.SSLSocketFactory factory = Tls12.createSocketFactory();
                if (conn instanceof HttpsURLConnection) {
                    // 走下面 openConnection 时注入
                }
                conn = (HttpURLConnection) url.openConnection();
                if (conn instanceof HttpsURLConnection) {
                    ((HttpsURLConnection) conn).setSSLSocketFactory(factory);
                }
            } else {
                conn = (HttpURLConnection) url.openConnection();
            }
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String body = readAll(in);
            return "HTTP " + code + " · " + body.length() + " bytes · " + snippet(body);
        } catch (Throwable t) {
            return "FAIL " + t.getClass().getSimpleName() + ": " + t.getMessage();
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** 明文 HTTP 对照：不经 TLS，用来区分「模拟器没网」与「TLS 握手失败」。 */
    private String probePlain(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            int code = conn.getResponseCode();
            return "HTTP " + code + "（说明本机网络栈通，问题在 TLS 或外网）";
        } catch (Throwable t) {
            return "FAIL " + t.getClass().getSimpleName() + ": " + t.getMessage()
                    + "（本机都不通，说明模拟器网络栈有问题）";
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String snippet(String body) {
        if (body == null) {
            return "";
        }
        String s = body.replace('\n', ' ').trim();
        return s.length() <= 120 ? s : s.substring(0, 120) + "…";
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) {
            return "";
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }
}

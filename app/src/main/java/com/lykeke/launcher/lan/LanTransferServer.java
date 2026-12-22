package com.lykeke.launcher.lan;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * 局域网文件传输服务器（domain 层）：车机当 HTTP 服务器，手机浏览器收发文件。
 *
 * <p>用纯 {@link ServerSocket} + 手写最小 HTTP，不引入任何 Web 框架或第三方库。
 * 监听 {@code 0.0.0.0}，手机与车机在同一 WiFi 下即可通过 {@link #listenUrl()} 访问。
 *
 * {@code http://<ip>:<port>/t/<token>/}，口令由 {@link LanTokenGate} 在 {@link #start}
 * 时现生成、不落盘、每次启动都不同。前缀之外什么都不服务——缺口令、错口令一路 403；
 * 前缀正确但少了结尾斜杠的地址 302 补齐。剥掉前缀之后仍是这五条：
 * {@code POST upload} 收文件（multipart 与 octet-stream 都认）／{@code GET list} 清单 JSON ／
 * {@code GET download?name=} 流式回传 ／{@code POST delete?name=} 删除。
 *
 * <p><b>下载与删除是破坏性动作，名字一律过 {@link SharedFileGuard}</b>：解析不出
 * 「确实落在这一个收件目录里的普通文件」就回 404，不做任何「清洗后照用」的容错。
 * 删除只收 POST——浏览器会预取 GET 链接，GET 删除等于装了个自动删文件的机关。
 *
 * <p>落盘先写同目录 {@code *.part} 临时文件、传完再 rename（熄火断电不会留半截文件）。
 *
 * <p><b>并发策略：单线程串行处理连接。</b>车机换文件是一对一操作，串行更省内存；
 * 每个连接有 15 秒 socket 超时，慢客户端卡不住 accept 循环。
 *
 * <p><b>日志只写异常类型，不写请求地址与对端信息，一行都不许拼口令</b>：
 * 口令进了 logcat，同机任何能读日志的应用都能拿到它，这道锁就白加了。
 */
public class LanTransferServer implements ILanTransferServer {

    private static final String TAG = "LanTransfer";

    /** 上传 / 清单 / 下载 / 删除四条路由（不含口令前缀）；下载用 GET，删除只收 POST。 */
    static final String UPLOAD_PATH = "/upload";
    static final String LIST_PATH = "/list";
    static final String DOWNLOAD_PATH = "/download";
    static final String DELETE_PATH = "/delete";

    /** 未完成文件的临时后缀。 */
    static final String PART_SUFFIX = ".part";

    /** 单连接读写超时 / accept 积压；上传按 8KB 分块读正文。 */
    private static final int SOCKET_TIMEOUT_MS = 15000;
    private static final int BACKLOG = 4;
    private static final int IO_BUFFER = 8192;

    private static final Comparator<ReceivedFile> BY_NAME = new Comparator<ReceivedFile>() {
        @Override
        public int compare(ReceivedFile a, ReceivedFile b) {
            return a.name.compareToIgnoreCase(b.name);
        }
    };

    private final File storageDir;

    /** 口令随机源；只在 {@link #start} 里用一次，留给单测注入固定种子的余地。 */
    private final Random random = new Random();

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile boolean running;
    private volatile int port;

    /**
     * 本次会话的口令：{@link #start} 时现生成，{@link #stop} 时作废，不落盘。
     *
     * <p>{@code volatile} 而不只是 final：accept 线程与界面线程读的是同一个字段，
     * 而它随服务启停变。空串表示「没有有效口令」，此时任何请求都过不了校验。
     */
    private volatile String token = LanTokenGate.EMPTY;

    private volatile Listener listener;

    /**
     * @param storageDir 收件目录，运行时由 {@code LanTransferService} 解析 SD 卡路径后注入
     */
    public LanTransferServer(File storageDir) {
        this.storageDir = storageDir;
    }

    @Override
    public synchronized void start(int port, Listener l) throws IOException {
        if (running) {
            return;
        }
        // 先挂回调：后面的启动失败要通过 onError 报回上层
        this.listener = l;
        if (!ensureStorageDir()) {
            notifyError("存储卡不可写，无法保存文件");
            throw new IOException("收件目录不可写");
        }
        try {
            ServerSocket socket = new ServerSocket(port, BACKLOG);
            serverSocket = socket;
            this.port = socket.getLocalPort();
        } catch (IOException e) {
            notifyError("端口 " + port + " 被占用或无法监听");
            throw e;
        }
        // 口令与监听成功绑在一起：起一次服务换一把，停服再开旧书签自动失效。
        // 放在监听起来之后生成：监听失败时不留一把「已经发出去却没人能用」的口令。
        token = LanTokenGate.newToken(random);
        running = true;
        acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        }, "lan-http-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        notifyStarted(listenUrl());
    }

    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        token = LanTokenGate.EMPTY;     // 停服即作废：本会话的凭证不许留到下一次
        closeQuietly(serverSocket);
        serverSocket = null;
        notifyStopped();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /**
     * 手机端要打开的地址：带一次性口令前缀，<b>以斜杠结尾</b>。
     *
     * <p>结尾那根斜杠不是装饰：页面里所有链接与 fetch 都是相对路径，浏览器按当前目录解析，
     * 少了斜杠会把 {@code /t/<token>} 当成文件名、把 {@code list} 拼成 {@code /t/list}，
     * 前缀当场被吃掉一段、整页按钮全 403。所以这里给出去的地址必须是目录形式。
     */
    @Override
    public String listenUrl() {
        String prefix = LanTokenGate.prefixOf(token);
        return "http://" + localIpv4() + ":" + port + (prefix == null ? "/" : prefix);
    }

    @Override
    public int receivedCount() {
        return receivedFiles().size();
    }

    /** 已收文件清单（读磁盘实时列举，正在传的 {@code .part} 不算）。 */
    public List<ReceivedFile> receivedFiles() {
        List<ReceivedFile> out = new ArrayList<ReceivedFile>();
        File[] files = storageDir == null ? null : storageDir.listFiles();
        if (files == null) {
            return out;
        }
        for (File f : files) {
            if (f.isFile() && !f.getName().endsWith(PART_SUFFIX)) {
                out.add(new ReceivedFile(f.getName(), f.length(), f.lastModified()));
            }
        }
        Collections.sort(out, BY_NAME);
        return out;
    }

    // ---------------- 连接处理 ----------------

    private void acceptLoop() {
        while (running) {
            Socket client = null;
            try {
                client = serverSocket.accept();
                handle(client);
            } catch (IOException e) {
                if (running) {
                    Log.w(TAG, "连接异常: " + e.getClass().getSimpleName());
                }
            } catch (RuntimeException e) {
                if (running) {
                    Log.w(TAG, "处理请求异常: " + e.getClass().getSimpleName());
                }
            } finally {
                closeQuietly(client);
            }
        }
    }

    private void handle(Socket client) throws IOException {
        client.setSoTimeout(SOCKET_TIMEOUT_MS);
        InputStream in = new BufferedInputStream(client.getInputStream());
        OutputStream out = new BufferedOutputStream(client.getOutputStream());
        HttpRequestParser.Head head;
        try {
            head = HttpRequestParser.parse(in);
        } catch (IOException e) {
            out.write(HttpResponder.text(400, "请求格式错误"));
            out.flush();
            return;
        }
        dispatch(head, in, out);
        out.flush();
    }

    /**
     *
     * <p>三道门按顺序：①前缀完全正确 → 剥掉前缀交给 {@link #dispatchRoute}；
     * ②前缀对但少结尾斜杠 → 302 补齐；③其余（缺口令 / 错口令 / 路径乱写）→ 403 人话页。
     * <b>403 分支不读、不写任何文件</b>，破坏性动作因此一道门都没进去。
     *
     * <p>前缀剥掉之后仍然 404 的分支是「有效口令下的未知路径」——先把口令这道门过了，
     * 404 与 403 的差别才不会泄露「这条路由存不存在」。
     */
    private void dispatch(HttpRequestParser.Head head, InputStream in, OutputStream out) throws IOException {
        String current = token;
        String route = LanTokenGate.routeOf(head.path(), current);
        if (route != null) {
            dispatchRoute(route, head, in, out);
            return;
        }
        String redirect = LanTokenGate.redirectOf(head.path(), current);
        if (redirect != null) {
            out.write(HttpResponder.redirect(redirect));
            return;
        }
        // 缺口令、错口令、路径乱写：一律 403，页面不回显收到的路径，也不含任何口令参数
        out.write(HttpResponder.forbiddenPage());
    }

    /** 口令已通过之后的路由表；四条名字全是相对前缀的路径。 */
    private void dispatchRoute(String path, HttpRequestParser.Head head, InputStream in, OutputStream out)
            throws IOException {
        boolean get = "GET".equals(head.method());
        boolean post = "POST".equals(head.method());
        if (get) {
            dispatchGet(path, head, out);
        } else if (post && UPLOAD_PATH.equals(path)) {
            handleUpload(head, in, out);
        } else if (post && DELETE_PATH.equals(path)) {
            LanSharedFileService.delete(storageDir, queryParam(head.query(), "name"), out);
        } else {
            out.write(HttpResponder.empty(404));
        }
    }

    /** GET 三条：上传页 / 清单 / 下载（头与正文全在 {@link LanSharedFileService#download}，分块流式、不整份读进内存）。其余路径一律 404。 */
    private void dispatchGet(String path, HttpRequestParser.Head head, OutputStream out)
            throws IOException {
        if ("/".equals(path) || "/index.html".equals(path)) {
            out.write(HttpResponder.html(HttpResponder.uploadPage()));
        } else if (LIST_PATH.equals(path)) {
            out.write(HttpResponder.json(HttpResponder.filesJson(receivedFiles())));
        } else if (DOWNLOAD_PATH.equals(path)) {
            LanSharedFileService.download(storageDir, queryParam(head.query(), "name"), out);
        } else {
            out.write(HttpResponder.empty(404));
        }
    }

    private void handleUpload(HttpRequestParser.Head head, InputStream in, OutputStream out) throws IOException {
        if (!ensureStorageDir()) {
            out.write(HttpResponder.json(500, HttpResponder.errorJson("存储卡不可写")));
            return;
        }
        List<ReceivedFile> saved = new ArrayList<ReceivedFile>();
        String boundary = boundaryOf(head.contentType());
        UploadPartWriter writer = boundary == null ? null : new UploadPartWriter(storageDir, saved);
        try {
            if (writer != null) {
                MultipartParser.parse(in, head.contentLength(), boundary, writer);
            } else {
                ReceivedFile file = saveRawBody(head, in);
                if (file != null) {
                    saved.add(file);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "接收文件失败: " + e.getClass().getSimpleName());
            if (writer != null) {
                writer.abort();
            }
        }
        if (saved.isEmpty()) {
            out.write(HttpResponder.json(400, HttpResponder.errorJson("没有收到文件")));
            return;
        }
        for (ReceivedFile f : saved) {
            notifyFileReceived(f.name, f.size);
        }
        out.write(HttpResponder.json(HttpResponder.filesJson(saved)));
    }

    /** 原始字节流上传：文件名取自 {@code X-File-Name} 头或 {@code ?name=} 查询串。 */
    private ReceivedFile saveRawBody(HttpRequestParser.Head head, InputStream in) throws IOException {
        long length = head.contentLength();
        if (length <= 0) {
            throw new IOException("缺少 Content-Length");
        }
        String name = head.header("x-file-name");
        if (name == null || name.isEmpty()) {
            name = queryParam(head.query(), "name");
        }
        File target = LanFileName.uniqueFile(storageDir, LanFileName.sanitize(name));
        File temp = new File(target.getPath() + PART_SUFFIX);
        long written = copy(in, temp, length);
        if (!temp.renameTo(target)) {
            temp.delete();
            throw new IOException("文件重命名失败");
        }
        return new ReceivedFile(target.getName(), written, target.lastModified());
    }

    /** 把 limit 字节从 in 拷到临时文件，返回实际字节数。 */
    private static long copy(InputStream in, File temp, long limit) throws IOException {
        OutputStream out = new BufferedOutputStream(new FileOutputStream(temp));
        long total = 0;
        try {
            byte[] buf = new byte[IO_BUFFER];
            while (total < limit) {
                int want = (int) Math.min(buf.length, limit - total);
                int n = in.read(buf, 0, want);
                if (n < 0) {
                    break;
                }
                out.write(buf, 0, n);
                total += n;
            }
            out.flush();
        } finally {
            closeQuietly(out);
        }
        return total;
    }

    // ---------------- 工具 ----------------

    /** 收件目录按需创建；不可写返回 false。 */
    private boolean ensureStorageDir() {
        if (storageDir == null) {
            return false;
        }
        if (!storageDir.isDirectory()) {
            storageDir.mkdirs();
        }
        return storageDir.isDirectory() && storageDir.canWrite();
    }

    /** 从 Content-Type 取 multipart boundary；非 multipart 返回 null。 */
    private static String boundaryOf(String contentType) {
        if (contentType == null) {
            return null;
        }
        if (!contentType.toLowerCase(Locale.US).startsWith("multipart/")) {
            return null;
        }
        String boundary = HttpRequestParser.headerParameter(contentType, "boundary");
        return boundary == null || boundary.isEmpty() ? null : boundary;
    }

    /** 取查询串参数值（已做百分号解码）；不存在返回 null。 */
    static String queryParam(String query, String key) {
        if (query == null || key == null) {
            return null;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0 || !key.equals(pair.substring(0, eq))) {
                continue;
            }
            String raw = pair.substring(eq + 1);
            try {
                return URLDecoder.decode(raw, "UTF-8");
            } catch (Exception e) {
                return raw;         // 百分号写法坏掉时按原样用，错误的名字后面还有守卫兜底
            }
        }
        return null;
    }

    /** 取本机局域网 IPv4；枚举不到时回落回环地址，保证 URL 形式合法。 */
    static String localIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()
                            && a.isSiteLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "本机地址枚举失败: " + e.getClass().getSimpleName());
        }
        return "127.0.0.1";
    }

    private static void closeQuietly(Closeable c) {
        if (c == null) {
            return;
        }
        try {
            c.close();
        } catch (IOException ignored) {
            // 关闭失败不影响主流程
        }
    }
    private void notifyStarted(String url) {
        Listener l = listener;
        if (l != null) {
            l.onStarted(url);
        }
    }

    private void notifyFileReceived(String name, long size) {
        Listener l = listener;
        if (l != null) {
            l.onFileReceived(name, size);
        }
    }

    private void notifyError(String reason) {
        Listener l = listener;
        if (l != null) {
            l.onError(reason);
        }
    }

    private void notifyStopped() {
        Listener l = listener;
        if (l != null) {
            l.onStopped();
        }
    }
}

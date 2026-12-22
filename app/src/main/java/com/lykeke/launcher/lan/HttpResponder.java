package com.lykeke.launcher.lan;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.nio.charset.Charset;
import java.util.List;

/**
 * HTTP 响应构造（domain 层，纯 Java）。
 *
 * <p>只做两件事：把字符串/字节拼成合法的 HTTP/1.1 响应、把数据拼成 JSON。
 * 不碰 Socket、不碰文件、不碰界面，所以可以纯单测。
 *
 * <p>页面文案与样式全部本项目自绘自写，不引用任何外部字符串与资源。
 * 手机端页面用 UTF-8 中文，Content-Length 按字节数精确计算，避免中文被截断。
 */
public final class HttpResponder {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static final String TYPE_HTML = "text/html; charset=utf-8";
    private static final String TYPE_JSON = "application/json; charset=utf-8";
    private static final String TYPE_TEXT = "text/plain; charset=utf-8";
    /** 下载响应体类型：二进制流，浏览器一律按文件落盘。 */
    private static final String TYPE_BINARY = "application/octet-stream";

    /** 下载文件名缺失时的回落名（不含扩展名，避免被当成某种可执行类型）。 */
    private static final String FALLBACK_DOWNLOAD_NAME = "download";

    /** RFC 5987 attr-char 里除字母数字外的允许字符；{@code * ' %} 三个必须编码，故不在其中。 */
    private static final String ATTR_CHARS = "!#$&+-.^_`|~";

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /** 上传页样式：窄屏自适应，按钮大一点，手机上好点。 */
    private static final String PAGE_STYLE =
            "body{font-family:sans-serif;margin:0;padding:20px;background:#0f1117;color:#f8fafc}"
            + "h1{font-size:20px;margin:0 0 6px}h2{font-size:16px;margin:22px 0 8px}"
            + ".hint{color:#9aa0b4;font-size:13px;margin:0 0 16px}"
            + "form{background:#1a1d27;border-radius:12px;padding:16px}"
            + "input[type=file]{display:block;width:100%;margin-bottom:12px;color:#f8fafc}"
            + "button{width:100%;height:48px;border:0;border-radius:10px;background:#3b82f6;"
            + "color:#fff;font-size:16px}button:disabled{opacity:.6}"
            + "#msg{min-height:20px;font-size:14px;color:#22c55e;margin:12px 0 0}"
            + "ul{list-style:none;padding:0;margin:0}"
            + "li{background:#1a1d27;border-radius:8px;padding:10px 12px;margin-bottom:8px;"
            + "font-size:14px;display:flex;justify-content:space-between;gap:10px;align-items:center}"
            + "li span{color:#9aa0b4;font-size:12px;white-space:nowrap}"
            + "li div{display:flex;gap:8px;align-items:center}"
            + "li a,li b.act{background:#2a2f3d;color:#f8fafc;border-radius:6px;padding:6px 10px;"
            + "font-size:13px;text-decoration:none;cursor:pointer}"
            + "li b.act.del{background:#7f1d1d}";

    /**
     * 上传页脚本：无刷新上传 + 上传后自动刷新清单。
     *
     * <p>清单每条带「下载」（{@code <a href>}，浏览器原生落盘）与「删除」
     * （{@code POST delete}，删完重拉一次清单）。名字一律经 {@code encodeURIComponent}：
     * 中文名与带空格的名字不编码，路径就成了另一条。
     *
     * 相对路径会被浏览器按当前目录解析、自动带上口令前缀。若在这里手拼
     * {@code '/list' + token}，加一条新动作就多一个漏拼的机会；相对路径把这件事
     * 从「记得写对」变成「结构上没有第二处要写」。
     *
     * <p>删除走 POST 而不是 GET：浏览器会预取 GET 链接，GET 删除等于装了个自动删文件的机关。
     */
    private static final String PAGE_SCRIPT =
            "var form=document.getElementById('up');"
            + "var msg=document.getElementById('msg');"
            + "function load(){fetch('list').then(function(r){return r.json()}).then(function(j){"
            + "var ul=document.getElementById('list');ul.innerHTML='';"
            + "(j.files||[]).forEach(function(f){var li=document.createElement('li');"
            + "var a=document.createElement('b');a.textContent=f.name;"
            + "var box=document.createElement('div');"
            + "var b=document.createElement('span');b.textContent=Math.round(f.size/1024)+' KB';"
            + "var dl=document.createElement('a');dl.textContent='下载';"
            + "dl.href='download?name='+encodeURIComponent(f.name);"
            + "var del=document.createElement('b');del.className='act del';del.textContent='删除';"
            + "del.onclick=function(){if(!confirm('删除 '+f.name+' ？')){return;}"
            + "fetch('delete?name='+encodeURIComponent(f.name),{method:'POST'})"
            + ".then(function(r){return r.json()}).then(function(x){"
            + "msg.textContent=x.ok?('已删除 '+f.name):('删除失败：'+(x.reason||'未知'));load();})"
            + ".catch(function(err){msg.textContent='删除失败：'+err;});};"
            + "box.appendChild(b);box.appendChild(dl);box.appendChild(del);"
            + "li.appendChild(a);li.appendChild(box);ul.appendChild(li);});});}"
            + "form.addEventListener('submit',function(e){e.preventDefault();"
            + "msg.textContent='上传中…';"
            + "fetch('upload',{method:'POST',body:new FormData(form)})"
            + ".then(function(r){return r.json()})"
            + ".then(function(j){msg.textContent=j.ok?('已收到 '+j.received+' 个文件'):('失败：'+(j.reason||'未知'));load();})"
            + ".catch(function(err){msg.textContent='上传失败：'+err;});});load();";

    /**
     * 403 页正文：一句人话 + 一句该怎么办，<b>不回显收到的路径、不含任何口令参数</b>。
     *
     * <p>把错的口令或整条路径写回页面上，等于把「试错反馈」送给正在猜口令的人；
     * 页面上只要写清楚去哪看正确地址就够了。
     */
    private static final String FORBIDDEN_HINT =
            "<p class='hint'>这个页面的地址带一次性口令，口令不对或已经过期。"
            + "请扫车机屏幕上显示的那个二维码，或重新开启车机的传输开关再扫一次。</p>";

    private HttpResponder() {
    }

    /** 200 HTML 响应。 */
    public static byte[] html(String body) {
        return response(200, TYPE_HTML, body.getBytes(UTF8));
    }

    /** 200 JSON 响应。 */
    public static byte[] json(String body) {
        return response(200, TYPE_JSON, body.getBytes(UTF8));
    }

    /** 指定状态码的 JSON 响应。 */
    public static byte[] json(int status, String body) {
        return response(status, TYPE_JSON, body.getBytes(UTF8));
    }

    /** 指定状态码的短文本响应。 */
    public static byte[] text(int status, String body) {
        return response(status, TYPE_TEXT, body.getBytes(UTF8));
    }

    /** 无正文响应（404 等）。 */
    public static byte[] empty(int status) {
        return response(status, TYPE_TEXT, new byte[0]);
    }

    /**
     * 302 跳转（只用于「口令前缀少一根斜杠」这一种情况）。
     *
     * <p><b>只用相对 Location</b>：{@code Location: <tokenPath>} 是绝对路径形式，
     * 浏览器会按同一主机同一端口补齐，不必拼 {@code http://ip:port}——
     * 车机 IP 由 DHCP 给、随时会变，服务端不该在这里再算一次自己是谁。
     *
     * @param location 已带口令前缀的路径，调用方保证其形如 {@code /t/<token>/}
     */
    public static byte[] redirect(String location) {
        String head = "HTTP/1.1 302 Found\r\n"
                + "Location: " + location + "\r\n"
                + "Content-Length: 0\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        return head.getBytes(UTF8);
    }

    /**
     * 403 页：口令缺失或不对时给手机端看的那一页。
     *
     * <p><b>不含 token 参数、不回显收到的路径</b>——只说不通行、去哪儿拿正确地址。
     * 把试错结果写回页面，等于替正在猜口令的人省一轮。
     */
    public static byte[] forbiddenPage() {
        StringBuilder sb = new StringBuilder(512);
        sb.append("<!DOCTYPE html><html lang='zh-CN'><head>")
                .append("<meta charset='utf-8'>")
                .append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
                .append("<title>需要口令</title><style>").append(PAGE_STYLE).append("</style>")
                .append("</head><body><h1>需要口令</h1>")
                .append(FORBIDDEN_HINT)
                .append("</body></html>");
        return response(403, TYPE_HTML, sb.toString().getBytes(UTF8));
    }

    /** 手机上传页：一个文件选择框 + 已收清单。 */
    public static String uploadPage() {
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<!DOCTYPE html><html lang='zh-CN'><head>")
                .append("<meta charset='utf-8'>")
                .append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
                .append("<title>车机文件传输</title><style>").append(PAGE_STYLE).append("</style>")
                .append("</head><body><h1>车机文件传输</h1>")
                .append("<p class='hint'>选择手机里的文件，上传到车机存储卡；已收到的文件可下载回手机或删除。</p>")
                .append("<form id='up' action='upload' method='post' enctype='multipart/form-data'>")
                .append("<input id='f' type='file' name='file' multiple>")
                .append("<button type='submit'>上传</button></form>")
                .append("<p id='msg'></p><h2>已收到的文件</h2><ul id='list'></ul>")
                .append("<script>").append(PAGE_SCRIPT).append("</script>")
                .append("</body></html>");
        return sb.toString();
    }

    /** 文件清单 JSON：{@code {"ok":true,"received":N,"files":[{"name","size","modified"}]}}。 */
    public static String filesJson(List<ReceivedFile> files) {
        JsonObject root = new JsonObject();
        root.addProperty("ok", true);
        JsonArray arr = new JsonArray();
        if (files != null) {
            for (ReceivedFile f : files) {
                JsonObject item = new JsonObject();
                item.addProperty("name", f.name);
                item.addProperty("size", f.size);
                item.addProperty("modified", f.modified);
                arr.add(item);
            }
        }
        root.add("files", arr);
        root.addProperty("received", arr.size());
        return root.toString();
    }

    /** 失败 JSON：{@code {"ok":false,"reason":"..."}}。 */
    public static String errorJson(String reason) {
        JsonObject root = new JsonObject();
        root.addProperty("ok", false);
        root.addProperty("reason", reason == null ? "未知错误" : reason);
        return root.toString();
    }

    /**
     * 下载响应头：200 + {@code application/octet-stream} + {@code Content-Disposition} + 精确长度。
     *
     * <p>只出<b>头</b>，正文由 {@link LanTransferServer} 用 8KB 缓冲流式写出——
     * 收件目录里有可能是几百 MB 的视频，整份读进内存会直接顶爆老车机 80MB 的上限。
     *
     * <p>文件名走 RFC 5987 的 {@code filename*=UTF-8''<百分号编码>}：
     * 中文名不许乱码、不许被截断。<b>不做</b>「ASCII 兜底 + {@code filename=} 双写」——
     * 双写只会让浏览器挑那个被替换成问号的版本，等于把好的名字盖掉。
     *
     * @param fileName 原始文件名（不会带路径，调用方已过 {@link SharedFileGuard}）；
     *                 null 或空串回落到 {@code download}
     * @param length   正文字节数；负数视为 0
     */
    public static byte[] downloadHead(String fileName, long length) {
        long size = length < 0 ? 0 : length;
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + TYPE_BINARY + "\r\n"
                + "Content-Length: " + size + "\r\n"
                + "Content-Disposition: attachment; filename*=UTF-8''"
                + percentEncode(nameOrFallback(fileName)) + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        return head.getBytes(UTF8);
    }

    /** 下载文件名：null / 全空白回落到 {@code download}，不让头部出现空文件名。 */
    private static String nameOrFallback(String fileName) {
        if (fileName == null) {
            return FALLBACK_DOWNLOAD_NAME;
        }
        String name = fileName.trim();
        return name.isEmpty() ? FALLBACK_DOWNLOAD_NAME : name;
    }

    /**
     * RFC 5987 的 att-value 百分号编码：非 attr-char 一律 {@code %XX}。
     *
     * <p>按 <b>UTF-8 字节</b>编码，不是按 char——中文一个字三字节，
     * 逐 char 编码浏览器解出来就是乱码。
     */
    private static String percentEncode(String value) {
        StringBuilder sb = new StringBuilder(value.length() * 3);
        for (byte b : value.getBytes(UTF8)) {
            int value0 = b & 0xFF;
            if (isAttrChar(value0)) {
                sb.append((char) value0);
            } else {
                sb.append('%').append(HEX[value0 >> 4]).append(HEX[value0 & 0x0F]);
            }
        }
        return sb.toString();
    }

    /** RFC 5987 attr-char：字母数字与 {@code !#$&+-.^_`|~}（{@code * ' %} 排除）。 */
    private static boolean isAttrChar(int value) {
        if (value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z'
                || value >= '0' && value <= '9') {
            return true;
        }
        return ATTR_CHARS.indexOf(value) >= 0;
    }

    private static byte[] response(int status, String contentType, byte[] body) {
        String head = "HTTP/1.1 " + status + " " + reason(status) + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        byte[] headBytes = head.getBytes(UTF8);
        byte[] out = new byte[headBytes.length + body.length];
        System.arraycopy(headBytes, 0, out, 0, headBytes.length);
        System.arraycopy(body, 0, out, headBytes.length, body.length);
        return out;
    }

    /** 状态码原因短语。未知状态码回落到 200 的短语，保证响应行格式合法。 */
    private static String reason(int status) {
        switch (status) {
            case 200:
                return "OK";
            case 400:
                return "Bad Request";
            case 403:
                return "Forbidden";
            case 404:
                return "Not Found";
            case 405:
                return "Method Not Allowed";
            case 413:
                return "Payload Too Large";
            case 500:
                return "Internal Server Error";
            default:
                return "OK";
        }
    }
}

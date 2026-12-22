package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>守三件派单点名的事：
 * <ol>
 *   <li><b>HUD</b>：首次出现时补「抬头显示（投在前挡风上的）」——图表里两处磁贴标题、
 *       设置页标题与首屏说明都要有；</li>
 *   <li><b>协议</b>：云盘页改叫「连接方式」（那一页的守卫在
 *       {@code CloudSettingsPageLayoutTest}，这里只守全局口径不再用「协议」当标题）；</li>
 *   <li><b>自签证书</b>：标为「高级」并解释成人话。</li>
 * </ol>
 *
 * <p>HUD 的两处（车道图磁贴 + 设置磁贴）都要改，因为用户在工具箱里先看到的是磁贴标题；
 * 只改设置页的话，他在点进去之前根本不知道那是什么。
 */
public class PlainLanguageTest {

    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String HUD_LAYOUT = "app/src/main/res/layout/page_hud_settings.xml";

    private String strings;

    @Before
    public void load() throws IOException {
        strings = read(STRINGS);
    }

    // ---------------- 1. HUD ----------------

    @Test
    public void hudIsSpelledOutWhereverItFirstAppears() {
        assertTrue("车道图磁贴标题要说「抬头显示」",
                strings.contains("<string name=\"hud_title\">抬头显示（投在前挡风上的）车道图</string>"));
        assertTrue("车道图磁贴要说「抬头显示」",
                strings.contains("<string name=\"toolbox_tile_hud\">抬头显示车道图</string>"));
        assertTrue("设置磁贴标题也要说「抬头显示」",
                strings.contains("<string name=\"toolbox_tile_hud_settings\">抬头显示设置</string>"));
        assertTrue("设置页标题也要说「抬头显示」",
                strings.contains("<string name=\"hudset_title\">抬头显示设置</string>"));
    }

    @Test
    public void hudSettingsPageExplainsTheAbbreviationOnTheFirstScreen() throws IOException {
        assertTrue("要有一句把 HUD 讲开的话",
                strings.contains("name=\"hudset_intro\""));
        assertTrue("这句话要同时说「没有这个设备就不用管这一页」",
                strings.contains("没有这个设备就不用管这一页"));
        String layout = read(HUD_LAYOUT);
        assertTrue("这句话必须常驻在设置页首屏", layout.contains("tv_hud_settings_intro"));
        assertTrue("并且要排在第一个设置段之前（首屏就看得到）",
                layout.indexOf("tv_hud_settings_intro")
                        < layout.indexOf("hud_settings_section_channel"));
    }

    /** 连接方式那一组也不再只甩缩写：SPP / BLE 都要带一个中文叫法。 */
    @Test
    public void bluetoothChannelsCarryAChineseName() {
        assertTrue(strings.contains("经典蓝牙（SPP）"));
        assertTrue(strings.contains("低功耗蓝牙（BLE）"));
        assertFalse("不许只剩英文缩写", strings.contains(">经典蓝牙 SPP<"));
    }

    // ---------------- 2. 协议 → 连接方式 ----------------

    @Test
    public void protocolIsRenamedToConnectionMethod() {
        assertTrue("云盘的连接方式说明必须还在",
                strings.contains("name=\"cloud_settings_scheme_label\">连接方式<"));
        // 全局：不许再有哪一句文案把「协议」当用户可见的标题词
        assertFalse("「服务器地址」已改成「地址」",
                strings.contains("name=\"cloud_settings_address_label\">服务器地址<"));
        assertFalse("「只填主机与路径即可，协议用下面两枚按钮切换」这句术语满天飞，已换掉",
                strings.contains("protocol"));
    }

    // ---------------- 3. 自签证书 ----------------

    @Test
    public void selfSignedCertificateIsMarkedAdvancedAndExplained() {
        assertTrue("证书一项要有「高级」字样", strings.contains("<string name=\"cloud_settings_cert_label\">证书</string>"));
        assertTrue("它的说明里要出现「高级」这个定位",
                strings.contains("高级：家用 NAS 常用「自签证书」"));
        assertTrue("还要用一句人话解释它是什么",
                strings.contains("自己给自己签的凭证"));
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        if (!file.isFile()) {
            file = new File(relativePath);
        }
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }

    /** 供单测断言「文案不是空壳」：三条核心白话都必须非空。 */
    @Test
    public void theThreeExplanationsAreNotPlaceholders() {
        assertTrue(strings.contains("抬头显示"));
        assertTrue(strings.contains("连接方式"));
        assertTrue(strings.contains("自签证书"));
    }
}

package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.cloud.CloudConfig;

import org.junit.Test;

/**
 *
 * <p>草稿是页面唯一的状态持有者（页面只绑事件、刷界面），所以「地址补协议、非法判定、
 * 已落盘值回填、协议与地址冲突提示」这几条逻辑必须在这里锁住——不 new 任何 View、
 * 不碰 SharedPreferences，也<b>不碰任何密码</b>（草稿按设计不持有明文）。
 */
public class CloudSettingsDraftTest {

    // ---------------- 1. 出厂态 ----------------

    @Test
    public void fromNullConfigGivesTheFactoryDraft() {
        CloudSettingsDraft draft = CloudSettingsDraft.from(null);
        assertEquals("", draft.address());
        assertEquals("", draft.userName());
        assertEquals("/", draft.rootPath());
        assertFalse("默认必须是加密 https", draft.allowPlainHttp());
        assertEquals(CloudSettingsDraft.UrlState.EMPTY, draft.urlState());
        assertFalse(draft.canSave());
    }

    @Test
    public void fromStoredConfigCopiesEveryField() {
        CloudSettingsDraft draft = CloudSettingsDraft.from(
                new CloudConfig("https://nas.local:5006/dav", "me", "/music", false, 200));
        assertEquals("https://nas.local:5006/dav", draft.address());
        assertEquals("me", draft.userName());
        assertEquals("/music", draft.rootPath());
        assertFalse(draft.allowPlainHttp());
        assertEquals(CloudSettingsDraft.UrlState.OK, draft.urlState());
        assertTrue(draft.canSave());
    }

    /** 已落盘地址是明文 http 时，协议按钮必须落在 http 上，否则一进页面就判非法。 */
    @Test
    public void storedPlainHttpAddressSelectsTheHttpChoice() {
        CloudSettingsDraft draft = CloudSettingsDraft.from(
                new CloudConfig("http://192.168.1.10:5005/dav", "", "/", false, 200));
        assertTrue("地址写的是 http://，协议按钮就得在 http 上", draft.allowPlainHttp());
        assertEquals(CloudSettingsDraft.UrlState.OK, draft.urlState());
    }

    /** 已落盘的起始目录再规范化一遍：写入方若留下尾斜杠，读回来也得是规范形态。 */
    @Test
    public void storedRootPathIsNormalized() {
        CloudSettingsDraft draft = CloudSettingsDraft.from(
                new CloudConfig("https://nas.local/dav", "", "/music/", false, 200));
        assertEquals("/music", draft.rootPath());
    }

    // ---------------- 2. 补协议 ----------------

    @Test
    public void bareHostGetsTheSelectedScheme() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setAddress("nas.local:5006/dav");
        assertEquals("https://nas.local:5006/dav", draft.normalizedUrl());
        draft.setAllowPlainHttp(true);
        assertEquals("http://nas.local:5006/dav", draft.normalizedUrl());
    }

    @Test
    public void addressWithSchemeIsKeptAsIs() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setAddress("https://nas.local/dav/");
        assertEquals("https://nas.local/dav", draft.normalizedUrl());
    }

    @Test
    public void whitespaceAroundTheAddressIsTrimmed() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setAddress("   nas.local/dav  ");
        assertEquals("nas.local/dav", draft.address());
        assertEquals("https://nas.local/dav", draft.normalizedUrl());
    }

    // ---------------- 3. 非法判定 ----------------

    @Test
    public void emptyAddressIsNeutralNotInvalid() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setAddress("   ");
        assertEquals(CloudSettingsDraft.UrlState.EMPTY, draft.urlState());
        assertFalse(draft.canSave());
        assertFalse("空地址不该报成「格式不对」", draft.schemeMismatch());
    }

    /** 用户手打 http:// 却选了 https：判定非法，且要能单独指出来。 */
    @Test
    public void explicitHttpUnderHttpsChoiceIsFlaggedAsMismatch() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setAddress("http://192.168.1.10:5005/dav");
        assertEquals(CloudSettingsDraft.UrlState.INVALID, draft.urlState());
        assertTrue(draft.schemeMismatch());
        assertNull(draft.normalizedUrl());
    }

    /** 只写路径没有主机：非法，且不是「协议冲突」那一类。 */
    @Test
    public void addressWithoutHostIsInvalidButNotAMismatch() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setAddress("/dav");
        assertEquals(CloudSettingsDraft.UrlState.INVALID, draft.urlState());
        assertFalse(draft.schemeMismatch());
    }

    /** 非 http(s) 的 scheme 一律拒绝，不许被「补前缀」顺手放过。 */
    @Test
    public void otherSchemesAreRejected() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setAddress("ftp://nas.local/dav");
        assertEquals(CloudSettingsDraft.UrlState.INVALID, draft.urlState());
        assertNull(draft.normalizedUrl());
    }

    /** 地址里塞 user:pass@ 的写法必须拒绝（凭证只走 Authorization 头）。 */
    @Test
    public void embeddedCredentialsAreRejected() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setAddress("https://me:secret@nas.local/dav");
        assertEquals(CloudSettingsDraft.UrlState.INVALID, draft.urlState());
    }

    // ---------------- 4. 起始目录 ----------------

    @Test
    public void rootPathIsNormalizedOnWrite() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setRootPath("music/./live/../");
        assertEquals("/music", draft.rootPath());
    }

    @Test
    public void blankRootPathFallsBackToServerRoot() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setRootPath("");
        assertEquals("/", draft.rootPath());
    }

    // ---------------- 5. 用户名 ----------------

    @Test
    public void userNameIsTrimmedAndNullBecomesEmpty() {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        draft.setUserName("  me  ");
        assertEquals("me", draft.userName());
        draft.setUserName(null);
        assertEquals("", draft.userName());
    }
}

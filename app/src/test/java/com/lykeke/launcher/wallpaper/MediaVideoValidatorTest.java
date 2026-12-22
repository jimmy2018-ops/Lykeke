package com.lykeke.launcher.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * {@link MediaVideoValidator} 单测：用假 {@code SizeReader} 替掉平台解码器，
 * 用同步 {@code Executor} 替掉线程池，验证「读得到就判、读不到就静默放行、绝不抛异常」。
 *
 * <p>平台 retriever 本身不在这里跑（JVM 上没有解码器），但它的异常类型全部在
 * {@link MediaVideoValidator#validate(String)} 里被兜住，所以这里用同样的异常类型覆盖。
 */
public class MediaVideoValidatorTest {

    /** 同步执行：不启线程，结果回调立刻发生，便于断言。 */
    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    /** 记录回调，并检查回调是否真的被投递。 */
    private static final class Recording implements VideoValidator.Callback {
        final List<String> paths = new ArrayList<String>();
        final List<ValidationResult> results = new ArrayList<ValidationResult>();

        @Override
        public void onValidated(String path, ValidationResult result) {
            paths.add(path);
            results.add(result);
        }
    }

    private Recording cb;

    @Before
    public void setUp() {
        cb = new Recording();
    }

    private static MediaVideoValidator validator(final int[] size, final RuntimeException failure) {
        return new MediaVideoValidator(new MediaVideoValidator.SizeReader() {
            @Override
            public int[] read(String path) {
                if (failure != null) {
                    throw failure;
                }
                return size;
            }
        }, DIRECT, new MediaVideoValidator.Poster() {
            @Override
            public void post(Runnable task) {
                task.run();
            }
        });
    }

    // ---------------- 1. 读得到宽高 ----------------

    @Test
    public void normalVideoIsJudgedByItsSize() {
        MediaVideoValidator v = validator(new int[]{1280, 720}, null);

        assertEquals(ValidationResult.LEVEL_OK, v.validate("/sdcard/demo.mp4").level());
        assertEquals(1280, v.validate("/sdcard/demo.mp4").width());
    }

    @Test
    public void oversizeVideoIsFlaggedForWarning() {
        MediaVideoValidator v = validator(new int[]{3840, 2160}, null);

        ValidationResult r = v.validate("/sdcard/4k.mp4");
        assertEquals(ValidationResult.LEVEL_OVERSIZE, r.level());
        assertTrue(r.shouldWarn());
    }

    // ---------------- 2. 读不到就静默放行 ----------------

    @Test
    public void emptyOrNullPathIsUnknown() {
        MediaVideoValidator v = validator(new int[]{1920, 1080}, null);

        assertEquals(ValidationResult.LEVEL_UNKNOWN, v.validate(null).level());
        assertEquals(ValidationResult.LEVEL_UNKNOWN, v.validate("").level());
        assertFalse("未知不弹提示", v.validate("").shouldWarn());
    }

    @Test
    public void missingMetadataIsUnknown() {
        assertEquals(ValidationResult.LEVEL_UNKNOWN,
                validator(null, null).validate("/sdcard/broken.mp4").level());
        assertEquals("宽高只读到一个也算读不到",
                ValidationResult.LEVEL_UNKNOWN, validator(new int[]{1280}, null)
                        .validate("/sdcard/half.mp4").level());
    }

    @Test
    public void readerFailuresNeverEscape() {
        RuntimeException[] failures = {
                new IllegalArgumentException("unsupported"),
                new RuntimeException("vendor rom"),
                new SecurityException("no storage permission"),
        };
        for (RuntimeException failure : failures) {
            MediaVideoValidator v = validator(null, failure);
            ValidationResult r = v.validate("/sdcard/denied.mp4");
            assertEquals("读失败一律转未知：" + failure.getClass().getSimpleName(),
                    ValidationResult.LEVEL_UNKNOWN, r.level());
            assertFalse(r.shouldWarn());
        }
    }

    @Test
    public void sizeParsingRejectsJunk() {
        assertNull(MediaVideoValidator.parseSize(null, "1080"));
        assertNull(MediaVideoValidator.parseSize("1280", null));
        assertNull(MediaVideoValidator.parseSize("abc", "1080"));
        assertNull(MediaVideoValidator.parseSize("0", "1080"));
        assertNull(MediaVideoValidator.parseSize("-1280", "720"));

        int[] parsed = MediaVideoValidator.parseSize(" 1280 ", "720");
        assertEquals(1280, parsed[0]);
        assertEquals(720, parsed[1]);
    }

    // ---------------- 3. 异步入口 ----------------

    @Test
    public void asyncCallbackCarriesTheSamePath() {
        MediaVideoValidator v = validator(new int[]{1920, 1080}, null);

        v.validateAsync("/sdcard/a.mp4", cb);

        assertEquals(1, cb.paths.size());
        assertEquals("路径原样带回，调用方才能丢弃过期结果", "/sdcard/a.mp4", cb.paths.get(0));
        assertEquals(ValidationResult.LEVEL_OK, cb.results.get(0).level());
    }

    @Test
    public void asyncWithNullCallbackIsIgnored() {
        MediaVideoValidator v = validator(new int[]{1280, 720}, null);

        v.validateAsync("/sdcard/a.mp4", null);   // 不抛异常即可

        assertEquals(0, cb.paths.size());
    }

    @Test
    public void asyncFailureStillDeliversUnknown() {
        MediaVideoValidator v = validator(null, new RuntimeException("boom"));

        v.validateAsync("/sdcard/bad.mp4", cb);

        assertEquals(1, cb.results.size());
        assertEquals(ValidationResult.LEVEL_UNKNOWN, cb.results.get(0).level());
        assertEquals("/sdcard/bad.mp4", cb.paths.get(0));
    }
}

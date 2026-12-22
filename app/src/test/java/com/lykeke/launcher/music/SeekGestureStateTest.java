package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>这类状态机的价值全在「同时发生」的那几条：手指按着时 ticker 还在跑、
 * 提交失败时要能回到开始拖之前的位置。逐条走一遍，比在真车上试出来再改便宜得多。
 */
public class SeekGestureStateTest {

    private static final int ORIGIN = 30000;

    private SeekGestureState gesture;

    @Before
    public void setUp() {
        gesture = new SeekGestureState();
    }

    @Test
    public void initialStateIsIdleAndFollowsPlayer() {
        assertEquals(SeekGestureState.State.IDLE, gesture.state());
        assertFalse("没在拖时必须跟随外部进度", gesture.shouldIgnoreExternalProgress());
    }

    @Test
    public void beginEntersDragging() {
        gesture.begin(ORIGIN);
        assertTrue(gesture.isDragging());
        assertEquals(SeekGestureState.State.DRAGGING, gesture.state());
    }

    @Test
    public void draggingIgnoresExternalProgress() {
        // 这条是「拖不动」缺陷的护栏：拖动中必须忽略 ticker 刷来的真实位置
        gesture.begin(ORIGIN);
        gesture.preview(90000);
        assertTrue(gesture.shouldIgnoreExternalProgress());
        assertEquals("外部进度不许覆盖预览值", 90000, gesture.previewMs());
    }

    @Test
    public void repeatedBeginKeepsTheOriginalAnchor() {
        // 手指抖动会连发 DOWN：原点不能被第二次 begin 覆盖，否则取消时回不到原位
        gesture.begin(ORIGIN);
        gesture.preview(60000);
        gesture.begin(60000);
        assertEquals(ORIGIN, gesture.cancel());
    }

    @Test
    public void previewBeforeBeginIsIgnored() {
        gesture.preview(90000);
        assertEquals(0, gesture.previewMs());
        assertFalse(gesture.isDragging());
    }

    @Test
    public void commitReturnsPreviewAndReturnsToIdle() {
        gesture.begin(ORIGIN);
        gesture.preview(120000);
        assertEquals(120000, gesture.commit());
        assertFalse("提交后必须回到 IDLE，进度条重新跟随播放器", gesture.isDragging());
        assertFalse(gesture.shouldIgnoreExternalProgress());
    }

    @Test
    public void commitWithoutDragHasNoTarget() {
        assertEquals(SeekGestureState.NO_POSITION, gesture.commit());
    }

    @Test
    public void cancelReturnsTheOriginPosition() {
        gesture.begin(ORIGIN);
        gesture.preview(150000);
        assertEquals(ORIGIN, gesture.cancel());
        assertFalse(gesture.isDragging());
    }

    @Test
    public void cancelWithoutDragHasNoOrigin() {
        assertEquals(SeekGestureState.NO_POSITION, gesture.cancel());
    }

    @Test
    public void commitThenCancelCannotRewindAnAlreadyCommittedPosition() {
        // 提交之后「取消」是无意义调用：位置已经交给播放器了，不许再把它拨回拖动原点，
        // 否则一次成功 seek 之后紧接着的一次取消会凭空把进度拉回 30 秒
        gesture.begin(ORIGIN);
        gesture.preview(45000);
        gesture.commit();
        assertEquals(SeekGestureState.NO_POSITION, gesture.cancel());
        assertEquals("已提交的位置不能被后续取消抹掉", 45000, gesture.previewMs());
    }

    @Test
    public void canDragAgainAfterCommit() {
        gesture.begin(ORIGIN);
        gesture.preview(50000);
        gesture.commit();
        gesture.begin(70000);
        gesture.preview(80000);
        assertEquals(80000, gesture.commit());
    }
}

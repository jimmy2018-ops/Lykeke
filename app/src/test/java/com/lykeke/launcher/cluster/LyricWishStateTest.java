package com.lykeke.launcher.cluster;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link LyricWishState} 的真值表与迁移（纯 JVM，无 Android）。
 *
 * <p>这一组补的是上一轮缺的那层：上一轮只钉了「源码里有没有那句话」，
 * 于是「让位走 hide()、把宿主意愿一起清掉」这种<b>语义</b>错误全绿通过，
 * 真机上是「撤掉皮肤后歌词条再也不回来」。这里把两个概念分开后的每一格都跑一遍。
 */
public class LyricWishStateTest {

    @Test
    public void freshStateShowsNothing() {
        LyricWishState state = new LyricWishState();
        assertFalse("没 show 过就什么都不挂", state.shouldBeShowing());
        assertFalse(state.isWanted());
        assertFalse(state.isSuppressed());
    }

    @Test
    public void showMakesItVisibleAndHideTakesItBack() {
        LyricWishState state = new LyricWishState();
        state.show();
        assertTrue("show 之后该挂在屏上", state.shouldBeShowing());
        assertTrue(state.isWanted());
        state.hide();
        assertFalse("hide 之后不再挂", state.shouldBeShowing());
        assertFalse(state.isWanted());
    }

    @Test
    public void suppressionHidesTheStripButKeepsTheHostWish() {
        LyricWishState state = new LyricWishState();
        state.show();
        state.suppress();
        assertTrue("让位取走窗，但宿主意愿仍是「要显示」", state.isWanted());
        assertTrue(state.isSuppressed());
        assertFalse("让位期间窗不在屏上", state.shouldBeShowing());
    }

    @Test
    public void unsuppressBringsTheStripBackWhenStillWanted() {
        LyricWishState state = new LyricWishState();
        state.show();
        state.suppress();
        state.unsuppress();
        assertFalse("抑制标记已清", state.isSuppressed());
        assertTrue("宿主意愿仍在，窗该回来", state.shouldBeShowing());
    }

    @Test
    public void hideDuringSuppressionCancelsTheRecovery() {
        LyricWishState state = new LyricWishState();
        state.show();
        state.suppress();
        state.hide();                       // 桌面退到后台：宿主要求撤掉
        state.unsuppress();                 // 皮肤跟着撤窗
        assertFalse("意愿已被清掉，撤掉皮肤也不得把副屏歌词弹起来", state.shouldBeShowing());
        assertFalse(state.isWanted());
    }

    @Test
    public void suppressionWithoutShowNeverShows() {
        LyricWishState state = new LyricWishState();
        state.suppress();
        state.unsuppress();
        assertFalse("原本就没要显示，解除抑制也不显示", state.shouldBeShowing());
    }

    @Test
    public void repeatedSuppressAndUnsuppressAreIdempotent() {
        LyricWishState state = new LyricWishState();
        state.show();
        state.suppress();
        state.suppress();
        assertTrue(state.isSuppressed());
        assertFalse(state.shouldBeShowing());
        state.unsuppress();
        state.unsuppress();
        assertFalse(state.isSuppressed());
        assertTrue("重复调用后仍能恢复", state.shouldBeShowing());
    }

    @Test
    public void showDuringSuppressionKeepsTheWindowHiddenUntilUnsuppress() {
        LyricWishState state = new LyricWishState();
        state.suppress();
        state.show();                       // 让位期间宿主又要显示了
        assertTrue("意愿记下了", state.isWanted());
        assertFalse("但抑制还在，窗仍不挂", state.shouldBeShowing());
        state.unsuppress();
        assertTrue("抑制一解除就挂回来", state.shouldBeShowing());
    }

    @Test
    public void hideAndShowAreIdempotent() {
        LyricWishState state = new LyricWishState();
        state.hide();
        state.hide();
        assertFalse(state.shouldBeShowing());
        state.show();
        state.show();
        assertTrue(state.shouldBeShowing());
    }
}

package com.lykeke.launcher.pip;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>两条分支对应两种真实情形：视图还挂在窗口上（surface 瞬时重建，屏要保住）、
 * 视图已被摘掉（用户真的走了，屏要放）。判据是纯 boolean 映射，所以这里能直接钉死，
 * 不必起模拟器。
 */
public class PipSurfacePolicyTest {

    @Test
    public void attachedViewMeansTransientRebuild() {
        assertTrue(PipSurfacePolicy.surfaceLostIsTransient(true));
    }

    @Test
    public void detachedViewMeansTerminalLoss() {
        assertFalse(PipSurfacePolicy.surfaceLostIsTransient(false));
    }
}

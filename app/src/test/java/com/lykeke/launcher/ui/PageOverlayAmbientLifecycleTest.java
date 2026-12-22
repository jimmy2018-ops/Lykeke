package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.Context;
import android.view.View;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 */
public class PageOverlayAmbientLifecycleTest {

    @Test
    public void oldDialogCallbackNeverClosesNewPage() {
        PageOverlay overlay = new PageOverlay(null, CapabilityGate.forTest(19));
        Dialog oldDialog = new Dialog(null);
        Dialog newDialog = new Dialog(null);
        FakeLifecycleView oldPage = new FakeLifecycleView(null, true);
        FakeLifecycleView newPage = new FakeLifecycleView(null, true);

        overlay.bindActiveForTest(oldDialog, oldPage, 1005);
        overlay.close();
        assertEquals(1, oldPage.closeCount.get());

        overlay.bindActiveForTest(newDialog, newPage, 1005);
        assertFalse("旧 Dialog 迟到回调不得匹配当前活跃页",
                overlay.handleDialogEnded(oldDialog));
        assertEquals("新页不得被旧 Dialog 回调误关", 0, newPage.closeCount.get());

        assertTrue("当前 Dialog 回调须关闭当前页",
                overlay.handleDialogEnded(newDialog));
        assertEquals(1, newPage.closeCount.get());
    }

    @Test
    public void hostResumeClosesPageWhenGateOrPageCheckRevokesAccess() {
        AtomicBoolean allowGate = new AtomicBoolean(true);
        ICapabilityGate revocableGate = new ICapabilityGate() {
            @Override
            public int sdkInt() {
                return 19;
            }

            @Override
            public boolean can(int capability) {
                return allowGate.get();
            }

            @Override
            public String reasonOf(int capability) {
                return "";
            }

            @Override
            public String unsupportedToast() {
                return "";
            }
        };

        PageOverlay overlay = new PageOverlay(null, revocableGate);
        FakeLifecycleView page = new FakeLifecycleView(null, true);
        overlay.bindActiveForTest(new Dialog(null), page, 1002);

        assertTrue(overlay.onHostResume());
        assertEquals(0, page.closeCount.get());

        allowGate.set(false);
        assertFalse(overlay.onHostResume());
        assertEquals(1, page.closeCount.get());

        allowGate.set(true);
        FakeLifecycleView pageRevokingSelf = new FakeLifecycleView(null, false);
        overlay.bindActiveForTest(new Dialog(null), pageRevokingSelf, 1002);
        assertFalse(overlay.onHostResume());
        assertEquals(1, pageRevokingSelf.closeCount.get());
    }

    private static final class FakeLifecycleView extends View
            implements PageOverlay.OverlayLifecycle, PageOverlay.ResumeCheck {

        final AtomicInteger closeCount = new AtomicInteger();
        private final boolean allowResume;

        FakeLifecycleView(Context context, boolean allowResume) {
            super(context);
            this.allowResume = allowResume;
        }

        @Override
        public void onOverlayClosed() {
            closeCount.incrementAndGet();
        }

        @Override
        public boolean onHostResumeCheck() {
            return allowResume;
        }
    }
}

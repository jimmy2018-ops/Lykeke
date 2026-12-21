package com.lykeke.launcher.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.view.View;
import android.view.ViewGroup;

import org.junit.Test;

/**
 * 关于页项目主页入口在普通态与隐藏入口武装态下的焦点链验证。
 */
public class AboutRepositoryFocusTest {

    @Test
    public void focusChainOrderCoversDonateRepositoryAndLicenses() {
        int[][] outOfOrderBounds = new int[][]{
                {400, 0, 480, 800}, // btn_about_repository
                {700, 0, 780, 800}, // license_1
                {100, 0, 220, 800}, // btn_about_donate_wechat
                {520, 0, 600, 800}, // license_0
                {240, 0, 360, 800}, // btn_about_donate_qq
        };
        assertArrayEquals(new int[]{2, 4, 0, 3, 1}, FocusChain.orderOf(outOfOrderBounds));
    }

    @Test
    public void unarmedSecretGatePreservesNormalFocusChainNeighbors() {
        RecordingView qq = viewWithId(101);
        RecordingView version = viewWithId(102);
        RecordingView repo = viewWithId(103);
        RecordingView license0 = viewWithId(104);
        RecordingGroup licensesBox = new RecordingGroup(license0);

        qq.setNextFocusDownId(repo.getId());
        repo.setNextFocusUpId(qq.getId());
        repo.setNextFocusDownId(license0.getId());
        license0.setNextFocusUpId(repo.getId());

        SecretTapGate unarmed = new SecretTapGate(AboutPage.SECRET_TAPS, null);
        AboutPage.linkRepositoryFocus(version, repo, true, licensesBox, unarmed);

        assertEquals(repo.getId(), qq.getNextFocusDownId());
        assertEquals(qq.getId(), repo.getNextFocusUpId());
        assertEquals(license0.getId(), repo.getNextFocusDownId());
        assertEquals(repo.getId(), license0.getNextFocusUpId());
        assertEquals(0, version.getNextFocusDownId());
    }

    @Test
    public void armedSecretGateStitchesRepositoryButtonBetweenVersionAndLicenses() {
        RecordingView version = viewWithId(102);
        RecordingView repo = viewWithId(103);
        RecordingView license0 = viewWithId(104);
        RecordingGroup licensesBox = new RecordingGroup(license0);
        SecretTapGate armed = armedGate();

        version.setNextFocusDownId(license0.getId());
        license0.setNextFocusUpId(version.getId());
        AboutPage.linkRepositoryFocus(version, repo, true, licensesBox, armed);

        assertEquals(repo.getId(), version.getNextFocusDownId());
        assertEquals(version.getId(), repo.getNextFocusUpId());
        assertEquals(license0.getId(), repo.getNextFocusDownId());
        assertEquals(repo.getId(), license0.getNextFocusUpId());

        AboutPage.linkRepositoryFocus(version, repo, true, new RecordingGroup(), armed);
        assertEquals(repo.getId(), version.getNextFocusDownId());
        assertEquals(repo.getId(), repo.getNextFocusDownId());
    }

    @Test
    public void unfocusableRepositoryButtonDoesNotEnterArmedChain() {
        RecordingView version = viewWithId(102);
        RecordingView unfocusableRepo = viewWithId(105);
        RecordingView license0 = viewWithId(104);
        RecordingGroup licensesBox = new RecordingGroup(license0);

        version.setNextFocusDownId(license0.getId());
        license0.setNextFocusUpId(version.getId());
        AboutPage.linkRepositoryFocus(version, unfocusableRepo, false, licensesBox, armedGate());

        assertEquals(license0.getId(), version.getNextFocusDownId());
        assertEquals(version.getId(), license0.getNextFocusUpId());
        assertEquals(0, unfocusableRepo.getNextFocusUpId());
        assertEquals(0, unfocusableRepo.getNextFocusDownId());
    }

    private static SecretTapGate armedGate() {
        return new SecretTapGate(AboutPage.SECRET_TAPS, new Runnable() {
            @Override
            public void run() {
            }
        });
    }

    private static RecordingView viewWithId(int id) {
        RecordingView view = new RecordingView();
        view.setId(id);
        return view;
    }

    private static final class RecordingView extends View {
        private int id;
        private int nextFocusUpId;
        private int nextFocusDownId;

        RecordingView() {
            super(null);
        }

        @Override public void setId(int id) { this.id = id; }
        @Override public int getId() { return id; }
        @Override public void setNextFocusUpId(int id) { this.nextFocusUpId = id; }
        @Override public int getNextFocusUpId() { return nextFocusUpId; }
        @Override public void setNextFocusDownId(int id) { this.nextFocusDownId = id; }
        @Override public int getNextFocusDownId() { return nextFocusDownId; }
    }

    private static final class RecordingGroup extends ViewGroup {
        private final View[] children;

        RecordingGroup(View... children) {
            super(null);
            this.children = children;
        }

        @Override public int getChildCount() { return children.length; }
        @Override public View getChildAt(int index) { return children[index]; }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) { }
    }
}

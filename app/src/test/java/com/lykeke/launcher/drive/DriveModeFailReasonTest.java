package com.lykeke.launcher.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

/**
 */
public class DriveModeFailReasonTest {

    @Test
    public void knownFailureReasonsMapToDistinctStringResources() {
        int[] mapped = {
                DriveModePageView.failReasonRes(DriveSceneWriter.REASON_CHANNEL_CLOSED),
                DriveModePageView.failReasonRes(DriveSceneWriter.REASON_CALL_FAILED),
                DriveModePageView.failReasonRes(DriveSceneWriter.REASON_REJECTED),
                DriveModePageView.failReasonRes(DriveSceneWriter.REASON_BAD_SCENE)
        };
        Set<Integer> distinct = new HashSet<Integer>();
        for (int resId : mapped) {
            assertNotEquals("已知失败原因不应落入通用兜底",
                    R.string.drive_mode_fail_generic, resId);
            distinct.add(Integer.valueOf(resId));
        }
        assertEquals("四种失败原因须对应四条独立文案资源", mapped.length, distinct.size());
    }

    @Test
    public void unknownOrNullErrorFallsBackToGenericResource() {
        assertEquals(R.string.drive_mode_fail_generic, DriveModePageView.failReasonRes(null));
        assertEquals(R.string.drive_mode_fail_generic, DriveModePageView.failReasonRes(""));
        assertEquals(R.string.drive_mode_fail_generic, DriveModePageView.failReasonRes("unknown"));
    }

    @Test
    public void rollbackUsesFailReasonResInsteadOfRawString() throws IOException {
        File direct = new File("app/src/main/java/com/lykeke/launcher/drive/DriveModePageView.java");
        File file = direct.isFile() ? direct : new File("../" + direct.getPath());
        String src = new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
        assertTrue("rollbackSwitch 须通过 failReasonRes 设置资源文案",
                src.contains("stateText.setText(failReasonRes(err))"));
    }
}

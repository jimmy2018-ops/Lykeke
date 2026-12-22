package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

/**
 * {@link TileRowCursor} 单测：方向键在行间 / 行内的落点推进规则。
 *
 * <p>这是无触摸屏搬移磁贴的「显示光标」那一半——左右不越行、上下换行后位置收敛、
 * 边界处原地不动。纯值对象，不需要存储与能力门。
 */
public class TileRowCursorTest {

    /** 上排一块、下排两块、小卡行一块。 */
    private static final int[] ROWS = {0, 1, 1, 2};

    private static final int ROW_COUNT = 3;

    @Test
    public void initialSitsOnThePickedTile() {
        TileRowCursor cursor = TileRowCursor.initial(ROWS, 1);

        assertEquals(TileRowRules.ROW_MAIN, cursor.row());
        assertEquals("下排的第 0 块", 0, cursor.position());
    }

    @Test
    public void initialReportsPositionWithinItsOwnRow() {
        TileRowCursor cursor = TileRowCursor.initial(ROWS, 2);

        assertEquals(TileRowRules.ROW_MAIN, cursor.row());
        assertEquals("下排的第 1 块", 1, cursor.position());
    }

    @Test
    public void initialOnOutOfRangeIndexFallsBackToOrigin() {
        assertEquals(0, TileRowCursor.initial(ROWS, -1).row());
        assertEquals(0, TileRowCursor.initial(ROWS, 99).row());
        assertEquals(0, TileRowCursor.initial(null, 0).row());
    }

    @Test
    public void leftAndRightStayInsideTheRow() {
        TileRowCursor start = TileRowCursor.initial(ROWS, 1);

        assertSame("已在行首，左键原地不动", start, start.move(ROWS, ROW_COUNT, TileRowCursor.Move.LEFT));
        TileRowCursor moved = start.move(ROWS, ROW_COUNT, TileRowCursor.Move.RIGHT);
        assertEquals(1, moved.position());
        assertSame("到行末右移也不越到下一行",
                moved, moved.move(ROWS, ROW_COUNT, TileRowCursor.Move.RIGHT));
    }

    @Test
    public void upAndDownChangeRow() {
        TileRowCursor start = TileRowCursor.initial(ROWS, 1);

        TileRowCursor up = start.move(ROWS, ROW_COUNT, TileRowCursor.Move.UP);
        assertEquals("上排只有一块，位置收敛到 0", TileRowRules.ROW_TOP, up.row());
        assertEquals(0, up.position());

        TileRowCursor down = up.move(ROWS, ROW_COUNT, TileRowCursor.Move.DOWN);
        assertEquals(TileRowRules.ROW_MAIN, down.row());
        assertEquals(0, down.position());
    }

    @Test
    public void topRowCannotGoUp() {
        TileRowCursor top = TileRowCursor.initial(ROWS, 0);
        assertSame("已在最上一行", top, top.move(ROWS, ROW_COUNT, TileRowCursor.Move.UP));
    }

    @Test
    public void smallRowCannotGoDown() {
        TileRowCursor small = TileRowCursor.initial(ROWS, 3);
        assertSame("已在最下一行", small,
                small.move(ROWS, ROW_COUNT, TileRowCursor.Move.DOWN));
    }

    @Test
    public void movingIntoShorterRowClampsThePosition() {
        TileRowCursor far = TileRowCursor.initial(ROWS, 2).move(ROWS, ROW_COUNT, TileRowCursor.Move.DOWN);
        assertEquals(TileRowRules.ROW_SMALL, far.row());
        assertEquals("小卡行只有一块，位置收到 0", 0, far.position());
    }

    @Test
    public void movingIntoEmptyRowLandsOnPositionZero() {
        int[] onlyTop = {0};
        TileRowCursor cursor = TileRowCursor.initial(onlyTop, 0)
                .move(onlyTop, ROW_COUNT, TileRowCursor.Move.DOWN);

        assertEquals(TileRowRules.ROW_MAIN, cursor.row());
        assertEquals(0, cursor.position());
    }

    @Test
    public void targetIndexResolvesToListIndex() {
        assertEquals("下排第 1 块在清单里的下标是 2",
                2, TileRowCursor.initial(ROWS, 1).move(ROWS, ROW_COUNT,
                        TileRowCursor.Move.RIGHT).targetIndex(ROWS));
        assertEquals("空行没有落点下标", -1, TileRowCursor.initial(new int[]{0}, 0)
                .move(new int[]{0}, ROW_COUNT, TileRowCursor.Move.DOWN).targetIndex(new int[]{0}));
    }

    @Test
    public void nullMoveKeepsCursor() {
        TileRowCursor cursor = TileRowCursor.initial(ROWS, 1);
        assertSame(cursor, cursor.move(ROWS, ROW_COUNT, null));
    }
}

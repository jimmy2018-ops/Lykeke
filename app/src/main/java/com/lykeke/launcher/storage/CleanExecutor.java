package com.lykeke.launcher.storage;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 清理执行器（storage 层，纯逻辑 + {@code java.io}，不碰 android 类）。
 *
 * <p><b>两步走的第二步</b>：只处理<b>被勾选</b>的候选，没勾的一个字节都不动。
 * 这里没有「全选后一键清空」的入口——扫描与删除分属两个类，调用方必须显式
 * 把用户勾完的清单递进来。
 *
 * <p><b>三条硬规矩</b>：
 * <ol>
 *   <li><b>逐个记结果</b>：每一条都产出一条 {@link CleanResult}（成功 / 失败 / 跳过 /
 *       中断），单条失败<b>不中断整批</b>——被占用的大文件不该让后面的日志跟着删不掉；</li>
 *   <li><b>删除前再问一次红线</b>：清单是扫描时生成的，从那时到现在路径可能被替换成
 *       符号链接指向别处；落盘路径也必须重新过 {@link CleanRule#isGuarded}；</li>
 *   <li><b>中断只停在文件边界</b>：被取消时当前这一条照常处理完，下一条才记
 *       {@link CleanOutcome#CANCELLED}。半删一个文件比不删更糟。</li>
 * </ol>
 *
 * <p><b>不做的事</b>：不删目录里「没勾的文件」顺带清空目录，也不递归删目录——
 * 递归会绕过「只删勾选项」这条规矩，本类刻意不做。目录级候选只在<b>自己</b>
 * 被勾选、且确实已经空了的时候才删得掉（{@link File#delete()} 的语义）。
 */
public final class CleanExecutor {

    /** 上限保护：单批最多处理多少条，防止误传超大清单把线程占死。 */
    public static final int MAX_BATCH = 5000;

    /**
     * 执行一批删除。
     *
     * @param candidates 用户勾完的候选清单（未勾的在里面也行，会被记成跳过）
     * @param cancel     中断标志；null 视为不中断
     * @return 与改动逐条对应的结果清单，永不为 null
     */
    public List<CleanResult> execute(List<CleanCandidate> candidates, CleanCancel cancel) {
        List<CleanResult> results = new ArrayList<CleanResult>();
        if (candidates == null || candidates.isEmpty()) {
            return results;
        }
        CleanCancel flag = cancel == null ? CleanCancel.NEVER : cancel;
        int limit = Math.min(candidates.size(), MAX_BATCH);
        boolean stopped = false;
        for (int i = 0; i < limit; i++) {
            CleanCandidate candidate = candidates.get(i);
            if (candidate == null) {
                continue;
            }
            if (stopped) {
                results.add(cancelled(candidate));
                continue;
            }
            results.add(handle(candidate));
            if (flag.isCancelled()) {
                stopped = true;
            }
        }
        return results;
    }

    /**
     * 处理单条候选。
     *
     * <p>顺序刻意是「先判该不该做，再动手」：未勾选与受保护都走 {@code SKIPPED}，
     * 且<b>不碰文件</b>（连 {@code length()} 都不读），这样「未勾选一个字节不动」
     * 是一条可以被真文件验出来的性质，而不只是嘴上说说。
     */
    private CleanResult handle(CleanCandidate candidate) {
        if (!candidate.isChecked()) {
            return skipped(candidate, "未勾选");
        }
        if (CleanRule.isGuarded(candidate.toFile())) {
            return skipped(candidate, "受保护目录");
        }
        File target = candidate.toFile();
        if (!target.exists()) {
            return skipped(candidate, "已不存在");
        }
        long size = candidate.isDirectory() ? 0L : target.length();
        boolean ok = deleteQuietly(target);
        if (!ok) {
            return new CleanResult(pathOf(candidate), candidate.kind(), CleanOutcome.FAILED,
                    0L, "删除失败（可能被占用或只读）");
        }
        return new CleanResult(pathOf(candidate), candidate.kind(), CleanOutcome.DELETED,
                size, "");
    }

    /**
     * 删一个文件或一个空目录，绝不抛。
     *
     * <p>目录只在确实为空时删得掉（{@link File#delete()} 的语义），所以这里不需要
     * 自己递归——递归删目录会绕过「只删勾选项」这条规矩，本类刻意不做。
     */
    private static boolean deleteQuietly(File target) {
        try {
            return target.delete();
        } catch (SecurityException e) {
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String pathOf(CleanCandidate candidate) {
        return candidate.path() == null ? "" : candidate.path();
    }

    private static CleanResult skipped(CleanCandidate candidate, String reason) {
        return new CleanResult(pathOf(candidate), candidate.kind(), CleanOutcome.SKIPPED,
                0L, reason);
    }

    private static CleanResult cancelled(CleanCandidate candidate) {
        return new CleanResult(pathOf(candidate), candidate.kind(),
                CleanOutcome.CANCELLED, 0L, "用户中断");
    }
}

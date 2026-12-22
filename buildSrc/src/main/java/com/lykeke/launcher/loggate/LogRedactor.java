package com.lykeke.launcher.loggate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 日志脱敏：报告落盘前的最后一道闸。
 *
 * <p>约束来自《项目约定》§3：报告里不得出现定位坐标、经纬度、VIN、账号/邮箱/手机号。
 * 所以不是「把日志写进报告」，而是「把日志过一遍这里再写进报告」。规则表是一次性构造的
 * 不可变列表（无全局可变状态），每条规则只做一件事，新敏感字段只需往表里加一行。</p>
 *
 * <p>宁可多打码不可漏：这些正则只作用于要落盘的报告文本，不参与任何业务判断，
 * 万一误伤一段普通日志，代价是排查时少看几个字符，反过来则是把车主信息写进仓库。</p>
 */
final class LogRedactor {

    static final String MASK = "<已脱敏>";

    private static final List<Rule> RULES = buildRules();

    private LogRedactor() {
    }

    private static List<Rule> buildRules() {
        List<Rule> rules = new ArrayList<Rule>();
        rules.add(Rule.redactValue("(?i)(password|passwd|pwd|token|secret|apikey|api_key|sessionid)\\s*[:=]\\s*[^\\s,;]+"));
        rules.add(Rule.redactValue("(?i)(account|accountname|username|user|phone|mobile|imei|imsi|iccid|"
                + "serialno|android_id)\\s*[:=]\\s*[^\\s,;]+"));
        rules.add(Rule.redactValue("(账号|帐号|用户名|车主|手机号|车架号|密码|口令|密钥|令牌)\\s*[:=]\\s*[^\\s,;]+"));
        // 经纬度成对出现时一并吃掉，别只打掉第一个数留下另一半。
        rules.add(Rule.redactValue("(?i)\\b(lat|latitude|lon|lng|long|longitude|altitude|bearing|speed)\\b"
                + "\\s*[:=]\\s*-?\\d+(\\.\\d+)?(\\s*[,/]\\s*-?\\d+(\\.\\d+)?)?"));
        rules.add(Rule.redactValue("(经度|纬度|坐标|定位)\\s*[:=]\\s*-?\\d+(\\.\\d+)?(\\s*[,/]\\s*-?\\d+(\\.\\d+)?)?"));
        rules.add(Rule.mask("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"));
        rules.add(Rule.mask("(?<!\\d)1[3-9]\\d{9}(?!\\d)"));
        rules.add(Rule.mask("(?i)\\b[A-F0-9]{2}(:[A-F0-9]{2}){5}\\b"));
        rules.add(Rule.mask("(?<![A-Za-z0-9])[A-HJ-NPR-Z0-9]{17}(?![A-Za-z0-9])"));
        rules.add(Rule.mask("-?\\d{1,3}\\.\\d{4,}\\s*,\\s*-?\\d{1,3}\\.\\d{4,}"));
        return Collections.unmodifiableList(rules);
    }

    /** 逐条规则扫过全文；返回的文本可以安全落盘成报告。 */
    static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String out = text;
        for (Rule rule : RULES) {
            out = rule.apply(out);
        }
        return out;
    }

    /** 一条脱敏规则：正则 + 替换模板。 */
    private static final class Rule {

        private final Pattern pattern;
        private final String replacement;

        private Rule(String regex, String replacement) {
            this.pattern = Pattern.compile(regex);
            this.replacement = replacement;
        }

        /** 整段替换成 {@link #MASK}，用于值本身就是敏感信息的情况。 */
        static Rule mask(String regex) {
            return new Rule(regex, MASK);
        }

        /** 保留「字段名=」，只把值打码：报告里仍能看出是哪个字段被保护了。 */
        static Rule redactValue(String regex) {
            return new Rule(regex, "$1=" + MASK);
        }

        String apply(String text) {
            return pattern.matcher(text).replaceAll(replacement);
        }
    }
}

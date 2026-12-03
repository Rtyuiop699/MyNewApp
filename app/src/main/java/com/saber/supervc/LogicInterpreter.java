package com.saber.supervc;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * مفسّر سكربت الإيماءات. أمثلة:
 *
 *   if fingers == 1 send led on
 *   else if fingers >= 2 && fingers < 5
 *       send servo 90
 *       send buzzer {fingers}
 *   else
 *       send led off
 *   end
 *
 * ويدعم أيضاً أقواس { } بدل end، و and/or، والتعليقات // و #.
 */
public final class LogicInterpreter {
    private LogicInterpreter() { }

    public interface CommandSink { void send(String command); }

    private static final Pattern ATOM = Pattern.compile(
            "^fingers\\s*(==|=|!=|>=|<=|>|<)\\s*(-?\\d+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEND = Pattern.compile("\\bsend\\b\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WORD = Pattern.compile("^[A-Za-z]+");

    private static class Frame {
        boolean parentActive, taken, active, inline, elseSeen;
    }

    public static void evaluate(int fingers, String script, CommandSink sink) {
        run(fingers, script, sink, null);
    }

    /** يعيد أول خطأ في السكربت أو null إن كان سليماً. */
    public static String validate(String script) {
        List<String> errors = new ArrayList<>();
        run(0, script, null, errors);
        return errors.isEmpty() ? null : errors.get(0);
    }

    private static void run(int fingers, String script, CommandSink sink, List<String> errors) {
        if (script == null || script.trim().isEmpty()) return;
        Deque<Frame> stack = new ArrayDeque<>();
        String[] lines = script.split("\\r?\\n");

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("//") || line.startsWith("#")) continue;
            int no = i + 1;

            if (line.startsWith("}")) {
                line = line.substring(1).trim();
                if (line.isEmpty()) { endBlock(stack, no, errors); continue; }
            }

            String kw = firstWord(line);
            String rest = line.substring(kw.length()).trim();
            String key = kw.toLowerCase(Locale.ROOT);

            if (!key.equals("else")) closeInline(stack);

            switch (key) {
                case "if": {
                    Frame f = new Frame();
                    f.parentActive = isActive(stack);
                    startBranch(f, rest, true, fingers, sink, errors, no);
                    stack.push(f);
                    break;
                }
                case "else": {
                    Frame f = stack.peek();
                    if (f == null) { err(errors, no, "else بدون if"); break; }
                    if (f.elseSeen) { err(errors, no, "else مكرر"); break; }
                    if (firstWord(rest).equalsIgnoreCase("if")) {
                        startBranch(f, rest.substring(2).trim(), true, fingers, sink, errors, no);
                    } else {
                        f.elseSeen = true;
                        startBranch(f, rest, false, fingers, sink, errors, no);
                    }
                    break;
                }
                case "end":
                case "endif":
                    endBlock(stack, no, errors);
                    break;
                case "send":
                    if (isActive(stack)) exec(rest, fingers, sink);
                    break;
                default:
                    err(errors, no, "أمر غير معروف: " + line);
            }
        }
    }

    private static void startBranch(Frame f, String text, boolean isIf, int fingers,
                                    CommandSink sink, List<String> errors, int no) {
        String cond = text;
        String cmd = null;
        Matcher m = SEND.matcher(text);
        if (m.find()) {
            cond = text.substring(0, m.start());
            cmd = m.group(1).trim();
            if (cmd.endsWith("}")) cmd = cmd.substring(0, cmd.length() - 1).trim();
        }
        cond = cond.trim().replaceAll("(?i)\\s*(then|\\{|:)$", "").trim();

        boolean result = true;
        if (isIf) {
            result = evalCondition(cond, fingers, errors, no);
        } else if (!cond.isEmpty()) {
            err(errors, no, "نص غير متوقع بعد else: " + cond);
        }

        boolean active = f.parentActive && !f.taken && result;
        if (active) f.taken = true;
        f.active = active;
        f.inline = cmd != null;
        if (cmd != null && active) exec(cmd, fingers, sink);
    }

    private static boolean evalCondition(String cond, int fingers, List<String> errors, int no) {
        if (cond.isEmpty()) { err(errors, no, "الشرط ناقص"); return false; }
        cond = cond.replaceAll("(?i)\\band\\b", "&&").replaceAll("(?i)\\bor\\b", "||");

        boolean any = false;
        for (String orPart : cond.split("\\|\\|")) {
            boolean all = true;
            for (String atom : orPart.split("&&")) {
                Boolean v = evalAtom(atom.trim(), fingers);
                if (v == null) {
                    err(errors, no, "شرط غير مفهوم: " + atom.trim());
                    v = false;
                }
                all &= v;
            }
            any |= all;
        }
        return any;
    }

    private static Boolean evalAtom(String atom, int fingers) {
        Matcher m = ATOM.matcher(atom);
        if (!m.matches()) return null;
        int value = Integer.parseInt(m.group(2));
        switch (m.group(1)) {
            case "==":
            case "=":  return fingers == value;
            case "!=": return fingers != value;
            case ">=": return fingers >= value;
            case "<=": return fingers <= value;
            case ">":  return fingers > value;
            default:   return fingers < value;
        }
    }

    private static void exec(String command, int fingers, CommandSink sink) {
        if (sink == null || command.isEmpty()) return;
        sink.send(command.replace("{fingers}", String.valueOf(fingers)));
    }

    private static boolean isActive(Deque<Frame> stack) {
        return stack.isEmpty() || stack.peek().active;
    }

    private static void closeInline(Deque<Frame> stack) {
        while (!stack.isEmpty() && stack.peek().inline) stack.pop();
    }

    private static void endBlock(Deque<Frame> stack, int no, List<String> errors) {
        closeInline(stack);
        if (stack.isEmpty()) err(errors, no, "end/} بدون if");
        else stack.pop();
    }

    private static String firstWord(String s) {
        Matcher m = WORD.matcher(s);
        return m.find() ? m.group() : "";
    }

    private static void err(List<String> errors, int no, String msg) {
        if (errors != null) errors.add("سطر " + no + ": " + msg);
    }
}

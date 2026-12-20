package copper.loader.mixin;

import copper.loader.container.*;
import copper.loader.util.*;
import org.spongepowered.asm.logging.*;
import java.io.*;
import java.util.*;

/**
 * Bridges Mixin's logging to Copper's {@link Log} system.
 *
 * <p>Non-error log messages are suppressed unless the active {@link MixinContainer}
 * has mixin logging enabled. Slf4j-style {@code {}} placeholders are substituted
 * directly so literal {@code %} characters in messages or stack traces are never
 * misinterpreted as format specifiers.</p>
 */
public class MixinEngineLogger extends LoggerAdapterAbstract {
    private final Map<Level, Log.Level> map;
    private final String prefix;

    public MixinEngineLogger(String name) {
        super(name);
        prefix = name + ":";

        map = new HashMap<>();
        map.put(Level.INFO, Log.Level.INFO);
        map.put(Level.WARN, Log.Level.WARN);
        map.put(Level.ERROR, Log.Level.ERROR);
        map.put(Level.FATAL, Log.Level.ERROR);
        map.put(Level.DEBUG, Log.Level.DEBUG);
        map.put(Level.TRACE, Log.Level.VERBOSE);
    }

    @Override
    public String getType() {
        return "Copper Logger";
    }

    @Override
    public void log(Level level, String text, Object ...args) {
        Container active = MixinEngine.getActiveScope();
        if (!shouldLog(level, active))
            return;
        Throwable trailing = null;
        int argCount = args != null ? args.length : 0;
        if (argCount > 0 && args[argCount - 1] instanceof Throwable t) {
            int placeholders = countPlaceholders(text);
            if (argCount > placeholders) {
                trailing = t;
                argCount--;
            }
        }
        String formatted = formatMessage(text, args, argCount);
        emit(level, active, formatted, trailing);
    }

    @Override
    public void log(Level level, String message, Throwable t) {
        Container active = MixinEngine.getActiveScope();
        if (!shouldLog(level, active))
            return;
        emit(level, active, message, t);
    }

    private boolean shouldLog(Level level, Container active) {
        boolean enabled = (active instanceof MixinContainer mc) && mc.isMixinLogEnabled();
        if (!enabled && (level != Level.ERROR && level != Level.FATAL))
            return false;
        Log.Level lv = map.get(level);
        return lv != null && lv.ordinal() <= Log.getLevel().ordinal();
    }

    private void emit(Level level, Container active, String message, Throwable t) {
        Log.Level lv = map.get(level);
        String scopeId = active != null ? active.id : "global";
        String out = message != null ? message : "";
        if (t != null) {
            StringWriter writer = new StringWriter();
            PrintWriter pw = new PrintWriter(writer);
            t.printStackTrace(pw);
            pw.flush();
            out = out + "\n" + writer;
        }
        Log.log(lv, prefix + scopeId, out);
    }

    private static int countPlaceholders(String text) {
        if (text == null)
            return 0;
        int count = 0;
        for (int idx = 0; (idx = text.indexOf("{}", idx)) != -1; idx += 2) {
            count++;
        }
        return count;
    }

    private static String formatMessage(String text, Object[] args, int argCount) {
        if (text == null)
            return "";
        if (argCount <= 0)
            return text;
        StringBuilder sb = new StringBuilder(text.length() + argCount * 16);
        int argIdx = 0;
        int pos = 0;
        while (argIdx < argCount) {
            int next = text.indexOf("{}", pos);
            if (next < 0)
                break;
            sb.append(text, pos, next);
            sb.append(args[argIdx++]);
            pos = next + 2;
        }
        sb.append(text, pos, text.length());
        return sb.toString();
    }

    @Override
    public void catching(Level level, Throwable t) {
        log(level, "Catching ".concat(t.toString()), t);
    }

    @Override
    public <T extends Throwable> T throwing(T t) {
        log(Level.ERROR, "Throwing ".concat(t.toString()), t);
        return t;
    }
}

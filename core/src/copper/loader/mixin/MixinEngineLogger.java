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
 * has mixin logging enabled. Slf4j-style {@code {}} placeholders are converted to
 * printf-style {@code %s}.</p>
 */
public class MixinEngineLogger extends LoggerAdapterAbstract {
    private Map<Level, Log.Level> map;
    private String prefix;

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
        boolean enabled = (active instanceof MixinContainer mc) && mc.isMixinLogEnabled();
        if (!enabled && (level != Level.ERROR && level != Level.FATAL))
            return;
        Log.Level lv = map.get(level);
        if (lv.ordinal() > Log.getLevel().ordinal())
            return;
        String scopeId = active != null ? active.id : "global";
        Throwable trailing = null;
        if (args != null && args.length > 0 && args[args.length - 1] instanceof Throwable t) {
            int placeholders = countPlaceholders(text);
            if (args.length > placeholders) {
                trailing = t;
                args = Arrays.copyOf(args, args.length - 1);
            }
        }
        String fmt = text.replace("{}", "%s");
        if (trailing != null) {
            StringWriter writer = new StringWriter();
            PrintWriter pw = new PrintWriter(writer);
            trailing.printStackTrace(pw);
            pw.flush();
            Log.log(lv, prefix + scopeId, fmt + "\n" + writer, args);
        } else {
            Log.log(lv, prefix + scopeId, fmt, args);
        }
    }

    private static int countPlaceholders(String text) {
        int count = 0;
        for (int idx = 0; (idx = text.indexOf("{}", idx)) != -1; idx += 2) {
            count++;
        }
        return count;
    }

    @Override
    public void log(Level level, String message, Throwable t) {
        if (map.get(level).ordinal() > Log.getLevel().ordinal())
            return;
        StringWriter writer = new StringWriter();
        PrintWriter pw = new PrintWriter(writer);
        t.printStackTrace(pw);
        pw.flush();
        log(level, message + "\n" + writer);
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

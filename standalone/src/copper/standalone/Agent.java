package copper.standalone;

import copper.loader.mixin.*;
import java.lang.instrument.*;

/**
 * JVM {@code Premain-Class} and {@code Launcher-Agent-Class} entry point for the standalone host.
 * Hands the instrumentation handle to {@link MixinAgent}.
 */
public class Agent {
    public static void premain(String arg, Instrumentation instrumentation) {
        MixinAgent.init(instrumentation);
    }

    public static void agentmain(String arg, Instrumentation instrumentation) {
        MixinAgent.init(instrumentation);
    }
}

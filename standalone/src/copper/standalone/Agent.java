package copper.standalone;

import copper.loader.hotswap.*;
import java.lang.instrument.*;

/**
 * JVM {@code Premain-Class} and {@code Launcher-Agent-Class} entry point for the standalone host.
 * Hands the instrumentation handle to {@link HotSwapAgent}.
 */
public class Agent {
    public static void premain(String arg, Instrumentation instrumentation) {
        HotSwapAgent.init(instrumentation);
    }

    public static void agentmain(String arg, Instrumentation instrumentation) {
        HotSwapAgent.init(instrumentation);
    }
}

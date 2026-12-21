package copper.loader.mixin;

import copper.loader.Vars;
import org.junit.Test;

import static org.junit.Assert.*;

public class MixinAuditTest {
    @Test
    public void testMixinAuditDefaultsToFalse() {
        Vars vars = new Vars();
        assertFalse(vars.mixinAudit);
    }

    @Test
    public void testAuditRunsCleanlyWithNoBrokenMixins() {
        MixinEngine.getInstance().audit();
    }
}

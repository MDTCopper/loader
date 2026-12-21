package copper.core.patch.impl;

import mindustry.mod.*;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import java.net.*;

@Pseudo
@Mixin(targets = "mindustry.mod.Scripts$ScriptModuleProvider")
public abstract class CScriptModuleProviderBackport {
    @Final
    @Shadow
    private Scripts this$0;

    @WrapOperation(method = "loadSource(Ljava/lang/String;Larc/files/Fi;Ljava/lang/Object;)Lrhino/module/provider/ModuleSource;",
        at = @At(value = "NEW", target = "Ljava/net/URI;"))
    private URI cInjectModNameToModuleUri(String uri, Operation<URI> original) throws URISyntaxException {
        return original.call(((ICScriptsAccessor) this$0).getCurrentMod().name + "/" + uri + ".js");
    }
}

package copper.core.patch.impl;

import arc.*;
import arc.files.*;
import copper.loader.*;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets = "mindustry.server.ServerLauncher")
public abstract class CServerLauncher {
    @WrapOperation(method = "init", at = @At(value = "INVOKE", target = "Larc/Settings;setDataDirectory(Larc/files/Fi;)V"))
    private void cReplaceDataFolder(Settings settings, Fi folder, Operation<Void> original) {
        original.call(settings, new Fi(Loader.vars.gameDataFolder));
    }
}

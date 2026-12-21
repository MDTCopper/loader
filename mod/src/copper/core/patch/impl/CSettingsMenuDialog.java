package copper.core.patch.impl;

import arc.scene.ui.layout.*;
import arc.struct.*;
import copper.core.ui.*;
import mindustry.ui.dialogs.*;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.*;

@Mixin(SettingsMenuDialog.class)
public abstract class CSettingsMenuDialog {
    @Shadow
    private Seq<SettingsMenuDialog.SettingsCategory> categories;
    @Unique
    private boolean rebuildingMenu = false;
    @Unique
    private ModSettingsCategory category;

    @Inject(method = "rebuildMenu", at = @At("HEAD"))
    private void cSortCategories(CallbackInfo ci) {
        if (category == null)
            category = new ModSettingsCategory();

        if (categories.isEmpty())
            categories.add(category);
        int i = categories.indexOf(c -> c instanceof ModSettingsCategory);
        if (i == -1)
            categories.insert(0, category);
        else if (i > 1)
            categories.swap(0, i);
        rebuildingMenu = true;
    }

    @WrapOperation(method = "rebuildMenu", at = @At(value = "INVOKE", target = "Ljava/util/Iterator;hasNext()Z"))
    private boolean cLimitBuiltCategory(Iterator<?> iterator, Operation<Boolean> original) {
        if (rebuildingMenu) {
            rebuildingMenu = false;
            return original.call(iterator);
        }
        return false;
    }

    @WrapOperation(method = "visible", at = @At(value = "INVOKE", target = "Larc/struct/Seq;get(I)Ljava/lang/Object;"))
    private Object cToggleModSettings(Seq<Table> list, int index, Operation<Object> original) {
        Object result = original.call(list, index);
        if (result instanceof ModSettingsCategory.SettingsTable)
            category.show();
        return result;
    }
}

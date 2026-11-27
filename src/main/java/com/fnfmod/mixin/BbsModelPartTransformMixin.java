package com.fnfmod.mixin;

import com.fnfmod.client.anim.BbsPartTransformCapture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reads BBS's animated bone matrices after capture and before rendering clears the cache. */
@Pseudo
@Mixin(targets = "mchorse.bbs_mod.forms.renderers.ModelFormRenderer", remap = false)
public abstract class BbsModelPartTransformMixin {
    @Inject(method = "renderBodyParts", at = @At(
            value = "INVOKE",
            target = "Lmchorse/bbs_mod/forms/renderers/ModelFormRenderer;captureMatrices(Lmchorse/bbs_mod/cubic/ModelInstance;)V",
            shift = At.Shift.AFTER
    ), remap = false, require = 0)
    private void fnfmod$captureAnimatedParts(@Coerce Object context, CallbackInfo callback) {
        BbsPartTransformCapture.capture(this, context);
    }
}

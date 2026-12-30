package qouteall.dimlib.mixin.common;

import it.unimi.dsi.fastutil.objects.ReferenceSet;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.tags.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Collection;

/** Access the binding operations normally performed when a registry freezes. */
@Mixin(Holder.Reference.class)
public interface IHolderReference<T> {
    @Invoker("bindValue")
    void dimlib_bindValue(T value);

    @Accessor("tags")
    ReferenceSet<TagKey<T>> dimlib_tags();

    @Invoker("bindTags")
    void dimlib_bindTags(Collection<TagKey<T>> tags);

    @Accessor("components")
    DataComponentMap dimlib_components();
}

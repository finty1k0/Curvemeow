package io.fin1k0.curvemeow.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.*;

import java.util.*;

/** Declaration order only controls the creative tab. No hotbar slots are reserved. */
public enum ToolKind {
    SELECT,
    TRIANGLE,
    QUAD,
    ERASE,
    CUT,
    ADD,
    TEMPLATE,
    VOXEL;

    public final String id = name().toLowerCase(Locale.ROOT);
    private RegistryObject<Item> item;

    public Item item() {
        return item.get();
    }

    public static ToolKind of(ItemStack stack) {
        return stack.getItem() instanceof EditorItem i ? i.kind : null;
    }

    public static void register(String namespace, IEventBus bus) {
        var items = DeferredRegister.create(ForgeRegistries.ITEMS, namespace);
        for (ToolKind kind : values())
            kind.item = items.register(kind.id, () -> new EditorItem(kind));
        items.register(bus);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (MissingMappingsEvent event) -> {
                    for (var mapping : event.getMappings(Registries.ITEM, namespace)) {
                        String path = mapping.getKey().getPath();
                        if (path.equals("grid") || path.equals("restore")) mapping.ignore();
                    }
                });
        var tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, namespace);
        tabs.register(
                "tools",
                () ->
                        CreativeModeTab.builder()
                                .title(Component.translatable("itemGroup.curvemeow"))
                                .icon(() -> new ItemStack(SELECT.item()))
                                .displayItems(
                                        (params, out) -> {
                                            for (ToolKind kind : values()) out.accept(kind.item());
                                        })
                                .build());
        tabs.register(bus);
    }

    private static final class EditorItem extends Item {
        private final ToolKind kind;

        EditorItem(ToolKind kind) {
            super(new Item.Properties().stacksTo(1));
            this.kind = kind;
        }

        @Override
        public Component getName(ItemStack stack) {
            if (kind != TEMPLATE) return super.getName(stack);
            return TemplateData.filled(stack)
                    ? Component.translatable("curvemeow.tool.named", TemplateData.name(stack))
                    : Component.translatable("curvemeow.tool.empty");
        }

        @Override
        public void appendHoverText(
                ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
            lines.add(
                    Component.translatable(getDescriptionId() + ".use")
                            .withStyle(ChatFormatting.AQUA));
            lines.add(
                    Component.translatable(getDescriptionId() + ".extra")
                            .withStyle(ChatFormatting.GRAY));
        }
    }
}

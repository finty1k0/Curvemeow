package io.fin1k0.curvemeow.item;

import com.github.luben.zstd.Zstd;
import com.github.luben.zstd.ZstdInputStream;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.nbt.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * The compressed recipe travels with this stack, including in inventory saves and creative copies.
 */
public final class TemplateData {
    private static final String KEY = "curvemeow:recipe";
    private static final int PACKED_LIMIT = 512 * 1024;
    public static final int NAME_LIMIT = 48;

    private TemplateData() {}

    public static boolean filled(ItemStack stack) {
        var tag = stack.getTagElement(KEY);
        return tag != null && tag.contains("mpd", Tag.TAG_BYTE_ARRAY);
    }

    public static String name(ItemStack stack) {
        var tag = stack.getTagElement(KEY);
        return tag == null ? "" : tag.getString("name");
    }

    public static boolean validName(String value) {
        return !value.isBlank()
                && value.length() <= NAME_LIMIT
                && value.codePoints().noneMatch(c -> Character.isISOControl(c) || c == 167);
    }

    /** Identifies the slot and revision that were in hand when the naming screen opened. */
    public static String reference(Player player) {
        var stack = player.getMainHandItem();
        if (ToolKind.of(stack) != ToolKind.TEMPLATE || stack.getCount() != 1)
            throw new Problem("tool.changed");
        var tag = stack.getTagElement(KEY);
        return player.getInventory().selected
                + ":"
                + (tag == null ? "" : tag.getString("id"))
                + ":";
    }

    public static void save(ItemStack stack, Design source, String name) {
        if (!validName(name)) throw new Problem("tool.invalid_name");
        if (source.history().isEmpty() && source.decals().isEmpty())
            throw new Problem("history.empty");
        byte[] data = Zstd.compress(Mpd.template(source, true).getBytes(StandardCharsets.UTF_8));
        if (data.length > PACKED_LIMIT) throw new Problem("template.size");
        var saved = new CompoundTag();
        saved.putString("id", UUID.randomUUID().toString());
        saved.putString("name", name);
        saved.putByteArray("mpd", data);
        stack.addTagElement(KEY, saved);
        stack.resetHoverName();
    }

    public static Mpd.Template read(ItemStack stack) {
        if (!filled(stack)) throw new Problem("tool.blank");
        byte[] bytes = stack.getTagElement(KEY).getByteArray("mpd");
        if (bytes.length > PACKED_LIMIT) throw new Problem("template.size");
        try (var input = new ZstdInputStream(new ByteArrayInputStream(bytes)).setLongMax(23)) {
            var raw = input.readNBytes(Mpd.TEMPLATE_LIMIT + 1);
            if (raw.length > Mpd.TEMPLATE_LIMIT) throw new Problem("template.size");
            var template = Mpd.read(new String(raw, StandardCharsets.UTF_8));
            if (!template.recipe()) throw new Problem("mpd.kind");
            return template;
        } catch (IOException e) {
            throw new Problem("tool.invalid_data");
        }
    }
}

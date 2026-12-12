package io.fin1k0.curvemeow.forge;

import io.fin1k0.curvemeow.diagnostic.Problem;

import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.NoSuchElementException;

/** Resolve translatable components on the receiving client, including nested MPD diagnostics. */
public final class Messages {
    private Messages() {}

    public static Component text(String key, Object... args) {
        return Component.translatable("curvemeow." + key, args);
    }

    public static Component failure(Throwable error) {
        if (error instanceof Problem problem) {
            var args = problem.arguments();
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Throwable cause) args[i] = failure(cause);
                else {
                    String value = String.valueOf(args[i]);
                    args[i] = value.length() > 160 ? value.substring(0, 160) + "…" : value;
                }
            }
            return text(problem.key(), args);
        }
        if (error instanceof NumberFormatException) return text("error.number");
        if (error instanceof IOException || error instanceof java.io.UncheckedIOException)
            return text("error.io");
        if (error instanceof IndexOutOfBoundsException || error instanceof NoSuchElementException)
            return text("error.incomplete");
        return text("error.failed");
    }
}

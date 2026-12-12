package io.fin1k0.curvemeow.diagnostic;

import java.util.Arrays;

/** Locale-neutral validation failure. The Minecraft boundary translates the key and arguments. */
public final class Problem extends IllegalArgumentException {
    private final String key;
    private final Object[] arguments;

    public Problem(String key, Object... arguments) {
        super(key + " " + Arrays.toString(arguments));
        this.key = key;
        this.arguments = arguments.clone();
        if (arguments.length > 0 && arguments[arguments.length - 1] instanceof Throwable cause)
            initCause(cause);
    }

    public String key() {
        return key;
    }

    public Object[] arguments() {
        return arguments.clone();
    }
}

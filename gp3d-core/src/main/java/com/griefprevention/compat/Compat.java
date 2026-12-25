package com.griefprevention.compat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class Compat {

    private Compat() {}

    public static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    public static String repeat(String s, int count) {
        if (count <= 0 || s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() * count);
        for (int i = 0; i < count; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public static <K, V> Map<K, V> mapOf(Object... kv) {
        if (kv.length == 0) {
            return Collections.emptyMap();
        }
        Map<K, V> m = new HashMap<>();
        for (int i = 0; i < kv.length - 1; i += 2) {
            m.put((K) kv[i], (V) kv[i + 1]);
        }
        return Collections.unmodifiableMap(m);
    }

    /** {@code List.of}: unmodifiable, and null elements are refused. */
    @SafeVarargs
    public static <T> List<T> listOf(T... elements) {
        return listCopyOf(Arrays.asList(elements));
    }

    /** {@code List.copyOf}: an unmodifiable snapshot, and null elements are refused. */
    public static <T> List<T> listCopyOf(Collection<? extends T> elements) {
        List<T> copy = new ArrayList<>(elements);
        for (T element : copy) {
            Objects.requireNonNull(element);
        }
        return Collections.unmodifiableList(copy);
    }

    /** {@code Files.readString}: UTF-8, and malformed input throws instead of being replaced. */
    public static String readString(Path path) throws IOException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(path))).toString();
    }

    /** {@code Files.writeString}: UTF-8, and text that cannot be encoded throws instead of being replaced. */
    public static void writeString(Path path, String text, OpenOption... options) throws IOException {
        ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(text));
        byte[] bytes = new byte[encoded.remaining()];
        encoded.get(bytes);
        Files.write(path, bytes, options);
    }
}

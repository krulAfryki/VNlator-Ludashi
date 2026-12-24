package com.winlator.cmod.core;

import com.winlator.cmod.math.Mathf;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Locale;

public class WineRegistryEditor implements Closeable {
    private final File file;
    // The whole hive, edited in memory and written once by close(): system.reg is several MB and a game start
    // does about a hundred lookups. ISO-8859-1 keeps every byte; Wine writes non-ASCII as \xNNNN anyway.
    private final StringBuilder content = new StringBuilder();
    private boolean readFailed = false;
    private boolean modified = false;
    private boolean createKeyIfNotExist = true;
    private int lastParentKeyPosition = 0;
    private String lastParentKey = "";

    public static class Location {
        public final int offset;
        public final int start;
        public final int end;

        public Location(int offset, int start, int end) {
            this.offset = offset;
            this.start = start;
            this.end = end;
        }

        public int length() {
            return end - start;
        }
    }

    public WineRegistryEditor(File file) {
        this.file = file;
        if (!file.isFile()) return;
        try {
            content.append(new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1));
        } catch (IOException e) {
            readFailed = true;
        }
    }

    /** Wine's .reg format: backslash and quote escaped, UTF-16 units outside ASCII as \xNNNN (as wineserver writes them). */
    private static String escape(String str) {
        StringBuilder sb = new StringBuilder(str.length() + 8);
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            if (c == '\\' || c == '"') sb.append('\\').append(c);
            else if (c > 0x7f) sb.append(String.format(java.util.Locale.ROOT, "\\x%04x", (int)c));
            else sb.append(c);
        }
        return sb.toString();
    }

    private static String unescape(String str) {
        if (str.indexOf('\\') == -1) return str;
        StringBuilder sb = new StringBuilder(str.length());
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            if (c != '\\' || i + 1 >= str.length()) {
                sb.append(c);
                continue;
            }
            char next = str.charAt(++i);
            if (next == 'x') {
                int end = i + 1, value = 0;
                while (end < str.length() && end < i + 5 && Character.digit(str.charAt(end), 16) != -1)
                    value = value * 16 + Character.digit(str.charAt(end++), 16);
                if (end == i + 1) sb.append('\\').append(next);
                else {
                    sb.append((char)value);
                    i = end - 1;
                }
            } else if (next == '\\' || next == '"') sb.append(next);
            else sb.append('\\').append(next);
        }
        return sb.toString();
    }

    private static boolean lineHasName(String line) {
        int index;
        return (index = line.indexOf('"')) != -1 &&
                (index = line.indexOf('"', index)) != -1 &&
                (index = line.indexOf('=', index)) != -1;
    }

    @Override
    public void close() {
        if (!modified || readFailed) return;
        File tempFile = FileUtils.createTempFile(file.getParentFile(), FileUtils.getBasename(file.getPath()));
        try {
            Files.write(tempFile.toPath(), content.toString().getBytes(StandardCharsets.ISO_8859_1));
            if (tempFile.renameTo(file)) modified = false;
        } catch (IOException e) {
        }
        tempFile.delete();
    }

    private void resetLastParentKeyPositionIfNeed(String newKey) {
        int lastIndex = newKey.lastIndexOf("\\");
        if (lastIndex == -1) {
            lastParentKeyPosition = 0;
            lastParentKey = "";
            return;
        }

        String parentKey = newKey.substring(0, lastIndex);
        if (!parentKey.equals(lastParentKey)) lastParentKeyPosition = 0;
        lastParentKey = parentKey;
    }

    public void setCreateKeyIfNotExist(boolean createKeyIfNotExist) {
        this.createKeyIfNotExist = createKeyIfNotExist;
    }

    private Location createKey(String key) {
        lastParentKeyPosition = 0;
        Location location = getParentKeyLocation(key);
        int offset = location != null ? Math.min(location.end + 1, content.length()) : content.length();

        long ticks1601To1970 = 86400L * (369 * 365 + 89) * 10000000;
        long currentTime = System.currentTimeMillis() + ticks1601To1970;
        String text = "\n[" + escape(key) + "] " + ((currentTime - ticks1601To1970) / 1000) +
                String.format(Locale.ENGLISH, "\n#time=%x%08x", currentTime >> 32, (int) currentTime) + "\n";
        content.insert(offset, text);
        modified = true;
        int end = offset + text.length() - 1;
        return new Location(offset, end, end);
    }

    public String getStringValue(String key, String name) {
        return getStringValue(key, name, null);
    }

    public String getStringValue(String key, String name, String fallback) {
        String value = getRawValue(key, name);
        return value != null ? value.substring(1, value.length() - 1) : fallback;
    }

    public void setStringValue(String key, String name, String value) {
        setRawValue(key, name, value != null ? "\"" + escape(value) + "\"" : "\"\"");
    }

    public Integer getDwordValue(String key, String name) {
        return getDwordValue(key, name, null);
    }

    public Integer getDwordValue(String key, String name, Integer fallback) {
        String value = getRawValue(key, name);
        return value != null ? Integer.decode("0x" + value.substring(6)) : fallback;
    }

    public void setDwordValue(String key, String name, int value) {
        setRawValue(key, name, "dword:" + String.format("%08x", value));
    }

    public void setHexValue(String key, String name, String value) {
        int start = (int) Mathf.roundTo(name.length(), 2) + 7;
        StringBuilder lines = new StringBuilder();
        for (int i = 0, j = start; i < value.length(); i++) {
            if (i > 0 && (i % 2) == 0) lines.append(",");
            if (j++ > 56) {
                lines.append("\\\n  ");
                j = 8;
            }
            lines.append(value.charAt(i));
        }
        setRawValue(key, name, "hex:" + lines);
    }

    public void setHexValue(String key, String name, byte[] bytes) {
        StringBuilder data = new StringBuilder();
        for (byte b : bytes)
            data.append(String.format(Locale.ENGLISH, "%02x", Byte.toUnsignedInt(b)));
        setHexValue(key, name, data.toString());
    }

    private String getRawValue(String key, String name) {
        lastParentKeyPosition = 0;
        Location keyLocation = getKeyLocation(key);
        if (keyLocation == null) return null;

        Location valueLocation = getValueLocation(keyLocation, name);
        if (valueLocation == null || valueLocation.end > content.length()) return null;
        return unescape(content.substring(valueLocation.start, valueLocation.end));
    }

    private void setRawValue(String key, String name, String value) {
        resetLastParentKeyPositionIfNeed(key);

        Location keyLocation = getKeyLocation(key);
        if (keyLocation == null) {
            if (createKeyIfNotExist) {
                keyLocation = createKey(key);
            } else return;
        }

        Location valueLocation = getValueLocation(keyLocation, name);
        if (valueLocation != null) {
            content.replace(valueLocation.start, valueLocation.end, value);
        } else {
            content.insert(Math.min(keyLocation.end, content.length()),
                    "\n" + (name != null ? "\"" + escape(name) + "\"" : "@") + "=" + value);
        }
        modified = true;
    }

    public void removeValue(String key, String name) {
        lastParentKeyPosition = 0;
        Location keyLocation = getKeyLocation(key);
        if (keyLocation == null) return;

        Location valueLocation = getValueLocation(keyLocation, name);
        if (valueLocation == null) return;
        removeRegion(valueLocation);
    }

    public boolean removeKey(String key) {
        return removeKey(key, false);
    }

    public boolean removeKey(String key, boolean removeTree) {
        lastParentKeyPosition = 0;
        boolean removed = false;
        if (removeTree) {
            Location location;
            while ((location = getKeyLocation(key, true)) != null) {
                if (removeRegion(location)) removed = true;
            }
        } else {
            Location location = getKeyLocation(key, false);
            if (location != null && removeRegion(location)) removed = true;
        }
        return removed;
    }

    private boolean removeRegion(Location location) {
        int from = Math.max(0, location.offset);
        boolean skipLine = from > 1 && content.charAt(from - 1) == '\n';
        int to = from + location.end - location.offset + (skipLine ? 1 : 0);
        content.delete(from, Math.min(to, content.length()));
        modified = true;
        return true;
    }

    /** Start of the first line at or after {@code from} that begins with {@code prefix}, or -1. */
    private int findLine(String prefix, int from) {
        for (int i = content.indexOf(prefix, from); i != -1; i = content.indexOf(prefix, i + 1)) {
            if (i == 0 || content.charAt(i - 1) == '\n') return i;
        }
        return -1;
    }

    /** End of the line starting at {@code start}: the index of its newline, or the end of the text. */
    private int lineEnd(int start) {
        int end = content.indexOf("\n", start);
        return end != -1 ? end : content.length();
    }

    private Location getKeyLocation(String key) {
        return getKeyLocation(key, false);
    }

    private Location getKeyLocation(String key, boolean keyAsPrefix) {
        int from = Math.min(lastParentKeyPosition, content.length());
        int lastIndex = key.lastIndexOf("\\");
        if (lastParentKeyPosition == 0 && lastIndex != -1) {
            int parent = findLine("[" + escape(key.substring(0, lastIndex)), 0);
            if (parent == -1) return null;
            lastParentKeyPosition = from = parent;
        }

        int line = findLine("[" + escape(key) + (!keyAsPrefix ? "]" : ""), from);
        if (line == -1) return null;
        int next = lineEnd(line) + 1;
        int offset = line - 1;
        int start = next;
        int emptyLines = 0;
        while (next < content.length()) {
            if (content.charAt(next) == '[') return new Location(offset, start, Math.max(-1, next - emptyLines - 1));
            int end = lineEnd(next);
            emptyLines = end == next ? emptyLines + 1 : 0;
            next = end + 1;
        }
        return new Location(offset, start, next - 1);
    }

    private Location getParentKeyLocation(String key) {
        String[] parts = key.split("\\\\");
        ArrayList<String> stack = new ArrayList<>(Arrays.asList(parts).subList(0, parts.length - 1));

        while (!stack.isEmpty()) {
            String currentKey = String.join("\\", stack);
            Location location = getKeyLocation(currentKey, true);
            if (location != null) return location;
            stack.remove(stack.size() - 1);
        }

        return null;
    }

    private Location getValueLocation(Location keyLocation, String name) {
        if (keyLocation.start == keyLocation.end) return null;
        name = name != null ? "\"" + escape(name) + "\"=" : "@=";
        int totalLength = 0;
        int start = -1;
        int end = -1;
        int offset = 0;

        for (int pos = keyLocation.start; pos < content.length() && totalLength < keyLocation.length(); ) {
            int eol = lineEnd(pos);
            String line = content.substring(pos, eol);
            if (start == -1) {
                if (line.startsWith(name)) {
                    offset = totalLength - 1;
                    start = totalLength + name.length();
                }
            } else if (line.isEmpty() || lineHasName(line)) {
                end = totalLength - 1;
                break;
            }
            totalLength += line.length() + 1;
            pos = eol + 1;
        }

        if (end == -1) end = totalLength - 1;
        return start != -1 ? new Location(keyLocation.start + offset, keyLocation.start + start, keyLocation.start + end) : null;
    }

    public void importReg(String regFile) {
        try {
            JSONObject jobj = new JSONObject(regFile);
            Iterator<String> iterator = jobj.keys();
            while (iterator.hasNext()) {
                String key = iterator.next();
                JSONArray entries = jobj.getJSONArray(key);
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject entry = entries.getJSONObject(i);
                    String type = entry.getString("type");
                    String name = (entry.getString("name").isEmpty()) ? null : entry.getString("name");
                    String value = entry.getString("value");
                    switch (type) {
                        case "String":
                            setStringValue(key, name, value);
                            break;
                        case "Dword":
                            setDwordValue(key, name, Integer.parseInt(value));
                            break;
                        default:
                            break;
                    }
                }
            }
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }
}

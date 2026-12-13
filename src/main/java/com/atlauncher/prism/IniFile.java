/*
 * ATLauncher - https://github.com/ATLauncher/ATLauncher
 * Copyright (C) 2013-2022 ATLauncher
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package com.atlauncher.prism;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The little bit of INI handling Prism's .cfg files need: set or remove keys in one section, leave every other line
 * as it is.
 */
final class IniFile {
    private IniFile() {
    }

    /**
     * @param values keys to set; a null value removes the key
     * @return the new file's bytes
     */
    static byte[] set(List<String> lines, String section, Map<String, String> values) {
        List<String> out = new ArrayList<>();
        Set<String> written = new HashSet<>();
        boolean hasSections = false;
        for (String line : lines) {
            if (line.trim().startsWith("[")) {
                hasSections = true;
                break;
            }
        }

        // files without sections (older Prism) are treated as all in the one section
        String current = hasSections ? null : section;
        int insertAt = hasSections ? -1 : 0;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (section.equals(current)) {
                    insertAt = out.size();
                }
                current = trimmed.substring(1, trimmed.length() - 1);
                out.add(line);
                continue;
            }
            int eq = line.indexOf('=');
            if (section.equals(current) && eq > 0) {
                String key = line.substring(0, eq).trim();
                if (values.containsKey(key)) {
                    if (values.get(key) != null && written.add(key)) {
                        out.add(key + "=" + escape(values.get(key)));
                    }
                    continue;
                }
            }
            out.add(line);
        }
        if (section.equals(current)) {
            insertAt = out.size();
        }

        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (entry.getValue() != null && !written.contains(entry.getKey())) {
                missing.add(entry.getKey() + "=" + escape(entry.getValue()));
            }
        }
        if (insertAt == -1) {
            out.add("[" + section + "]");
            insertAt = out.size();
        }
        // keep the new keys before any blank lines that end the section
        while (insertAt > 0 && out.get(insertAt - 1).trim().isEmpty()) {
            insertAt--;
        }
        out.addAll(insertAt, missing);

        StringBuilder sb = new StringBuilder();
        for (String line : out) {
            sb.append(line).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * @return the value of a key in a section (or anywhere, in a file without sections), or null
     */
    static String get(List<String> lines, String section, String key) {
        String current = null;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                current = trimmed.substring(1, trimmed.length() - 1);
                continue;
            }
            int eq = line.indexOf('=');
            if (eq > 0 && (current == null || section.equals(current)) && line.substring(0, eq).trim().equals(key)) {
                return line.substring(eq + 1).trim();
            }
        }
        return null;
    }

    /** Qt writes values with commas, quotes or a leading space in quotes. */
    private static String escape(String value) {
        if (value.matches("[A-Za-z0-9_./:@+\\- ]*") && !value.startsWith(" ") && !value.endsWith(" ")) {
            return value;
        }
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}

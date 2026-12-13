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
package com.atlauncher.easypacks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The list of easy setup packs, read from easy-packs/packs.json. See easy-packs/README.md for how to write one.
 */
public class EasyPackList {
    public int formatVersion = 1;
    /** mods every pack gets on top of its own (a pack listing the same mod overrides the default) */
    public List<EasyPackMod> defaults = new ArrayList<>();
    public List<Category> categories = new ArrayList<>();
    public List<EasyPack> packs = new ArrayList<>();

    public static class Category {
        /** what packs use in their "category" field, e.g. "building" */
        public String id;
        /** shown on the button, e.g. "Building" */
        public String name;
        /** one short line under the name */
        public String description;
    }

    public static class EasyPack {
        public String id;
        public String name;
        public String description;
        public String category;
        /** 1 is tried first, then 2, and so on. Packs without one come last. */
        public Integer priority;
        /** "fabric" (default) or "quilt" */
        public String loader = "fabric";
        public List<EasyPackMod> mods = new ArrayList<>();

        public String getLoader() {
            return loader == null || loader.trim().isEmpty() ? "fabric" : loader.trim().toLowerCase();
        }

        public List<EasyPackMod> requiredMods() {
            return mods.stream().filter(m -> !m.optional).collect(Collectors.toList());
        }

        @Override
        public String toString() {
            return name == null ? id : name;
        }
    }

    public static class EasyPackMod {
        /** Modrinth project ID (like "AANobbMI") or slug (like "sodium") */
        public String id;
        /** only a note for whoever edits the file; the launcher doesn't need it */
        public String name;
        /** installed when it has a release for the chosen version, but never holds the pack back */
        public boolean optional = false;
        /** also count beta releases of this mod (for mods that never publish a full release) */
        public boolean allowBeta = false;
    }

    /**
     * @return the category's packs in priority order, each with the default mods added
     */
    public List<EasyPack> packsIn(String categoryId) {
        return packs.stream().filter(p -> categoryId.equalsIgnoreCase(p.category))
                .sorted(Comparator.comparingInt((EasyPack p) -> p.priority == null ? Integer.MAX_VALUE : p.priority))
                .map(this::withDefaults)
                .collect(Collectors.toList());
    }

    private EasyPack withDefaults(EasyPack pack) {
        EasyPack copy = new EasyPack();
        copy.id = pack.id;
        copy.name = pack.name;
        copy.description = pack.description;
        copy.category = pack.category;
        copy.priority = pack.priority;
        copy.loader = pack.loader;
        copy.mods = new ArrayList<>(pack.mods == null ? new ArrayList<>() : pack.mods);
        if (defaults != null) {
            for (EasyPackMod mod : defaults) {
                if (mod.id != null && copy.mods.stream().noneMatch(m -> mod.id.equalsIgnoreCase(m.id))) {
                    copy.mods.add(mod);
                }
            }
        }
        return copy;
    }

    /**
     * @return what is wrong with the file, or an empty list if nothing
     */
    public List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (categories == null || categories.isEmpty()) {
            problems.add("no categories");
        }
        if (packs == null) {
            problems.add("no packs");
            return problems;
        }
        if (defaults != null && defaults.stream().anyMatch(m -> m.id == null || m.id.trim().isEmpty())) {
            problems.add("a default mod has no id");
        }
        for (EasyPack pack : packs) {
            String name = pack.id == null ? "a pack" : pack.id;
            if (pack.id == null || pack.id.trim().isEmpty()) {
                problems.add("a pack has no id");
            }
            if (pack.category == null || categories == null
                    || categories.stream().noneMatch(c -> c.id != null && c.id.equalsIgnoreCase(pack.category))) {
                problems.add(name + ": category \"" + pack.category + "\" isn't in the categories list");
            }
            if (!pack.getLoader().equals("fabric") && !pack.getLoader().equals("quilt")) {
                problems.add(name + ": loader must be fabric or quilt");
            }
            if (pack.mods != null && pack.mods.stream().anyMatch(m -> m.id == null || m.id.trim().isEmpty())) {
                problems.add(name + ": a mod has no id");
            } else if (withDefaults(pack).requiredMods().isEmpty()) {
                problems.add(name + ": needs at least one mod that isn't optional (counting the defaults)");
            }
        }
        return problems;
    }
}

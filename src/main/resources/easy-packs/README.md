# Easy setup packs

`packs.json` is the list the launcher's **Create Pack → Easy setup** uses. The launcher downloads it from this
repository's `main` branch every time someone opens easy setup, so a change here reaches everyone without a launcher
update. A copy is also built into the launcher for when it's offline.

## Default mods

`defaults` lists mods that every pack gets on top of its own `mods`. They count like a pack's own mods: a default
that isn't `"optional": true` must have a release for a Minecraft version before any pack can use that version. If a
pack lists the same mod itself, the pack's entry (and its `optional` setting) wins.

Libraries that are only there because another mod needs them (Architectury API, GeckoLib, and so on) can be marked
optional: they're still installed when a mod needs them.

Multi Keybinds and Keybind Profiles aren't in this list: the launcher's Minecraft updater adds them to every Fabric
and Quilt instance itself.

## Categories

Each category is one button on the "What do you like to do?" screen.

```json
{ "id": "building", "name": "Building", "description": "Build big things faster" }
```

## Packs

```json
{
    "id": "building-lite",
    "name": "Building (without WorldEdit)",
    "description": "Shown under the pack name.",
    "category": "building",
    "priority": 2,
    "loader": "fabric",
    "mods": [
        { "id": "bEpr0Arc", "name": "Litematica" },
        { "id": "gvQqBUqZ", "name": "Lithium", "optional": true }
    ]
}
```

- `id`: any short name, unique in the file.
- `category`: the `id` of one of the categories.
- `priority`: `1` is tried first, then `2`, and so on.
- `loader`: `fabric` (default) or `quilt`.
- `mods`: Modrinth project IDs or slugs (the ID is on the mod's Modrinth page, under "Technical information"; the
  slug is the end of its URL). `name` is only a note for you.
  - `"optional": true`: installed when it has a release for the chosen Minecraft version, but never holds the pack
    back.
  - `"allowBeta": true`: count this mod's beta releases too, for mods that never publish full releases.
- Mods those mods need (like Fabric API) are added automatically.

## How the launcher picks

1. For each pack in the category, it finds the Minecraft versions where **every** non-optional mod has a release.
2. It picks the newest of those versions, and the pack with the lowest priority number that works on it.
3. The person can pick another Minecraft version from the list; the launcher then uses the lowest priority number
   that works on that version.

So when a mod gets discontinued, add a new pack in the same category with a replacement mod. The old pack keeps
working on the versions its mods support, and the new one takes over on newer versions.

## Testing a list before publishing

Put your edited file at `configs/easy-packs.json` in the launcher's folder. The launcher uses that file instead of
the one on GitHub while it's there, and writes the reason to its log if the file has a mistake.

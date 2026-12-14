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
package com.atlauncher.modpackupdates;

/**
 * The parts of a Modrinth version needed to update a file to it.
 */
public class ModrinthFileVersion {
    public final String versionId;
    public final String projectId;
    public final String versionNumber;
    public final String fileName;
    public final String url;
    public final String sha1;
    /** SHA-512 of the file, when known (files that aren't from Modrinth may only have this one). */
    public String sha512;
    /** Modrinth projects this version needs ("required" dependencies). */
    public java.util.List<String> requiredProjects = new java.util.ArrayList<>();
    /** MC OS: the github.com/MCOperatingSystem repository of a file from an MC OS mod's release, else null. */
    public String mcosRepo;

    public ModrinthFileVersion(String versionId, String projectId, String versionNumber, String fileName, String url,
            String sha1) {
        this.versionId = versionId;
        this.projectId = projectId;
        this.versionNumber = versionNumber;
        this.fileName = fileName;
        this.url = url;
        this.sha1 = sha1;
    }
}

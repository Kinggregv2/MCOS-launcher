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
package com.atlauncher.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.atlauncher.Gsons;

public class OfflineAccountTest {
    @Test
    public void createsAccountLikeMinecraftOfflineMode() {
        MicrosoftAccount account = MicrosoftAccount.createOffline("Notch");

        assertTrue(account.offline);
        assertEquals("Notch", account.minecraftUsername);
        // the UUID Minecraft itself gives an offline player called Notch
        assertEquals(UUID.fromString("b50ad385-829d-3141-a216-7e7d7539ba7f"), account.getRealUUID());
        assertEquals("legacy", account.getUserType());
        assertEquals(32, account.getAccessToken().length());
        assertNotEquals(account.getAccessToken(), MicrosoftAccount.createOffline("Notch").getAccessToken());
        assertTrue(account.ensureAccessTokenValid());
        assertTrue(account.ensureAccountIsLoggedIn());
    }

    @Test
    public void survivesSavingAndLoading() {
        MicrosoftAccount account = MicrosoftAccount.createOffline("Player_1");

        MicrosoftAccount loaded = Gsons.DEFAULT.fromJson(Gsons.DEFAULT.toJson(account), MicrosoftAccount.class);

        assertTrue(loaded.offline);
        assertEquals(account.minecraftUsername, loaded.minecraftUsername);
        assertEquals(account.uuid, loaded.uuid);
        assertEquals(account.getAccessToken(), loaded.getAccessToken());
    }
}

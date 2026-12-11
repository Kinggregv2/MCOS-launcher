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

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

import com.atlauncher.network.NetworkAllowlist;

/**
 * Opens connections only to the servers MC OS is allowed to talk to (see {@link NetworkAllowlist}), checking every
 * redirect too.
 */
final class AllowedConnections {
    private static final int MAX_REDIRECTS = 5;

    private AllowedConnections() {
    }

    interface Setup {
        void apply(HttpURLConnection connection) throws IOException;
    }

    /**
     * @return a connection that has been sent (its response code is available)
     */
    static HttpURLConnection open(String url, Setup setup) throws IOException {
        String current = url;
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            if (!NetworkAllowlist.isAllowedUrl(current)) {
                throw new IOException("Not allowed to connect to " + current);
            }

            HttpURLConnection connection = (HttpURLConnection) new URL(current).openConnection();
            connection.setInstanceFollowRedirects(false);
            setup.apply(connection);

            int status = connection.getResponseCode();
            if (status / 100 != 3) {
                return connection;
            }

            String location = connection.getHeaderField("Location");
            connection.disconnect();
            if (location == null) {
                throw new IOException("Redirect without a location from " + current);
            }
            current = new URL(new URL(current), location).toString();
        }
        throw new IOException("Too many redirects from " + url);
    }
}

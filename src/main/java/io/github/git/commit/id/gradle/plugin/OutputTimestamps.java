/*
 * This file is part of git-commit-id-gradle-plugin.
 *
 * git-commit-id-gradle-plugin is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * git-commit-id-gradle-plugin is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with git-commit-id-gradle-plugin.  If not, see <http://www.gnu.org/licenses/>.
 */

package io.github.git.commit.id.gradle.plugin;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Date;
import javax.annotation.Nullable;
import pl.project13.core.GitCommitIdExecutionException;

/**
 * Parses the timestamp for reproducible builds, see
 * {@link GitCommitIdPluginExtension#getReproducibleBuildOutputTimestamp()}.
 */
final class OutputTimestamps {
    private OutputTimestamps() {
    }

    /**
     * Parses the timestamp for reproducible builds.
     *
     * @param timestamp either the number of seconds since the epoch or an ISO 8601 timestamp
     * @return the parsed timestamp or {@code null} if no timestamp was given
     * @throws GitCommitIdExecutionException if the timestamp can not be parsed
     */
    @Nullable
    static Date parse(@Nullable String timestamp) throws GitCommitIdExecutionException {
        if (timestamp == null || timestamp.trim().isEmpty()) {
            return null;
        }
        String value = timestamp.trim();
        try {
            if (value.chars().allMatch(Character::isDigit)) {
                return Date.from(Instant.ofEpochSecond(Long.parseLong(value)));
            }
            return Date.from(OffsetDateTime.parse(value).toInstant());
        } catch (NumberFormatException | DateTimeParseException e) {
            throw new GitCommitIdExecutionException(
                "Invalid timestamp for reproducible builds: '" + value + "'. Expected the number"
                    + " of seconds since the epoch or an ISO 8601 timestamp"
                    + " (e.g. 2026-12-05T10:00:00Z).", e);
        }
    }
}

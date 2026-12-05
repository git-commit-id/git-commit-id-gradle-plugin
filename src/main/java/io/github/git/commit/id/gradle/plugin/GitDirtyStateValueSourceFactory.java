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

import org.gradle.api.Project;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Provider;

/**
 * Creates the {@link GitDirtyStateValueSource}. Kept in a separate class, so that the
 * {@code ValueSource} API (Gradle 6.1+) is only loaded when it is actually available.
 */
final class GitDirtyStateValueSourceFactory {
    private GitDirtyStateValueSourceFactory() {
    }

    static Provider<Boolean> create(
            Project project,
            DirectoryProperty dotGitDirectory,
            Provider<Boolean> includeUntracked) {
        return project.getProviders().of(GitDirtyStateValueSource.class, spec -> {
            spec.getParameters().getDotGitDirectory().set(dotGitDirectory);
            spec.getParameters().getIncludeUntracked().set(includeUntracked);
        });
    }
}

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

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;

/**
 * A {@link ValueSource} (Gradle 6.1+) that determines on every build if the repository is dirty.
 * Using a {@link ValueSource} ensures the value is re-computed for every build, even when the
 * configuration cache is used.
 * See {@link GitDirtyState#isDirty(java.io.File, boolean)}.
 */
public abstract class GitDirtyStateValueSource
        implements ValueSource<Boolean, GitDirtyStateValueSource.Parameters> {
    /**
     * The parameters of the {@link GitDirtyStateValueSource}.
     */
    public interface Parameters extends ValueSourceParameters {
        /**
         * The git directory of the repository.
         *
         * @return The git directory of the repository
         */
        DirectoryProperty getDotGitDirectory();

        /**
         * If untracked files should be considered as changes.
         *
         * @return If untracked files should be considered as changes
         */
        Property<Boolean> getIncludeUntracked();
    }

    @Override
    public Boolean obtain() {
        return GitDirtyState.isDirty(
            getParameters().getDotGitDirectory().get().getAsFile(),
            getParameters().getIncludeUntracked().get());
    }
}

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

import java.io.File;
import java.io.IOException;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import pl.project13.core.util.GitDirectories;

/**
 * Determines if the working tree of a git repository is "dirty", i.e. has uncommitted changes.
 * The result is used as input of the {@link GitCommitIdPluginGenerationTask}, so that the task
 * re-runs when the repository changes from clean to dirty (or vice versa) and the
 * {@code git.dirty} property does not get stale.
 */
final class GitDirtyState {
    private GitDirtyState() {
    }

    /**
     * Checks if the repository is dirty in the same way as git-commit-id-plugin-core does.
     *
     * @param dotGitDirectory The {@code .git} directory (or file) of the repository
     * @param includeUntracked If untracked files should be considered as changes. The native git
     *     implementation ({@code git status -s}) considers them, while the JGit implementation
     *     (like {@code git describe --dirty}) ignores them.
     * @return {@code true} if the repository is dirty, {@code false} otherwise or if the state
     *     could not be determined (the task itself will report a proper error in that case).
     */
    static boolean isDirty(File dotGitDirectory, boolean includeUntracked) {
        GitDirectories gitDirectories = GitCommitIdPlugin.lookupGitDirectories(
            dotGitDirectory.getParentFile(), dotGitDirectory);
        if (gitDirectories == null) {
            return false;
        }
        try (Repository repository = new FileRepositoryBuilder()
                .setGitDir(gitDirectories.getGitDir())
                .setWorkTree(gitDirectories.getDotGit().getParentFile())
                .setMustExist(true)
                .build();
             Git git = Git.wrap(repository)) {
            Status status = git.status().call();
            boolean hasChanges = !(status.getAdded().isEmpty()
                && status.getChanged().isEmpty()
                && status.getRemoved().isEmpty()
                && status.getMissing().isEmpty()
                && status.getModified().isEmpty()
                && status.getConflicting().isEmpty());
            return hasChanges || (includeUntracked && !status.getUntracked().isEmpty());
        } catch (IOException | GitAPIException | RuntimeException e) {
            return false;
        }
    }
}

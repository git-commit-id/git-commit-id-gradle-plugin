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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import pl.project13.core.GitCommitIdExecutionException;
import pl.project13.core.util.GitDirLocator;

/**
 * Helper to locate the git directories of a project, based on the {@link GitDirLocator} of
 * git-commit-id-plugin-core.
 * <ul>
 *   <li>the {@code .git} of a project might be located in any of its parent directories
 *   (e.g. for a subproject of a multi-project build)</li>
 *   <li>the {@code .git} might be a file pointing to the actual git directory
 *   (e.g. {@code gitdir: ../.git/modules/X} for a submodule or
 *   {@code gitdir: /repo/.git/worktrees/X} for a linked worktree)</li>
 *   <li>the git directory of a linked worktree only contains the worktree specific files
 *   (e.g. {@code HEAD}), while the shared files (e.g. {@code refs}) are located in the directory
 *   referenced by its {@code commondir} file</li>
 * </ul>
 *
 * <p>TODO: Rework with the next release of git-commit-id-plugin-core.
 * The {@link GitDirLocator} resolves a linked worktree to the shared git directory (as needed by
 * JGit), but it does not expose the worktree specific git directory (that contains the
 * {@code HEAD} of the worktree). Hence {@link #resolveGitDir(File)} still reads the
 * {@code gitdir:} of a {@code .git} file itself. Once git-commit-id-plugin-core offers a public
 * method that returns both directories, this class should be replaced by it.
 */
final class GitDirectories {
    private GitDirectories() {
    }

    /**
     * Searches the given directory and all of its parents for a {@code .git} directory or file.
     *
     * @param projectDirectory the directory to start the search from
     * @return the first {@code .git} found, or {@code projectDirectory/.git} if none was found
     */
    @Nonnull
    static File findDotGit(@Nonnull File projectDirectory) {
        File defaultDotGit = new File(projectDirectory.getAbsoluteFile(), ".git");
        // with "useNativeGit" the locator returns the working tree that contains the .git
        File workTree = lookup(projectDirectory, defaultDotGit, true);
        return workTree != null ? new File(workTree, ".git") : defaultDotGit;
    }

    /**
     * Resolves the actual git directory of a {@code .git} directory or file, that contains the
     * {@code HEAD}. For a linked worktree this is the worktree specific git directory
     * (e.g. {@code /repo/.git/worktrees/X}).
     *
     * @param dotGit a {@code .git} directory or a {@code .git} file
     * @return the git directory or {@code null} if it can not be determined
     */
    @Nullable
    static File resolveGitDir(@Nullable File dotGit) {
        if (dotGit == null || !dotGit.exists()) {
            return null;
        }
        if (dotGit.isDirectory()) {
            return dotGit;
        }
        String gitDir = readFirstLine(dotGit);
        if (gitDir == null || !gitDir.startsWith("gitdir:")) {
            return null;
        }
        File resolved = new File(gitDir.substring("gitdir:".length()).trim());
        if (!resolved.isAbsolute()) {
            resolved = new File(dotGit.getParentFile(), resolved.getPath());
        }
        resolved = resolved.toPath().normalize().toFile();
        return resolved.isDirectory() ? resolved : null;
    }

    /**
     * Resolves the common git directory, which contains e.g. the {@code refs}.
     * For a linked worktree this is the git directory of the main working tree,
     * in all other cases it is the git directory itself.
     *
     * @param dotGit a {@code .git} directory or a {@code .git} file
     * @return the common git directory or {@code null} if it can not be determined
     */
    @Nullable
    static File resolveCommonDir(@Nullable File dotGit) {
        if (dotGit == null || !dotGit.exists()) {
            return null;
        }
        // without "useNativeGit" the locator returns the (common) git directory
        return lookup(dotGit.getParentFile(), dotGit, false);
    }

    @Nullable
    private static File lookup(File projectDirectory, File dotGit, boolean useNativeGit) {
        try {
            return new GitDirLocator(projectDirectory, useNativeGit, false)
                .lookupGitDirectory(dotGit);
        } catch (GitCommitIdExecutionException e) {
            return null;
        }
    }

    @Nullable
    private static String readFirstLine(File file) {
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            return lines.isEmpty() ? null : lines.get(0).trim();
        } catch (IOException e) {
            return null;
        }
    }
}

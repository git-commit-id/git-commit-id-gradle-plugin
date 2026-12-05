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

import groovy.lang.Closure;
import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import javax.annotation.Nullable;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.RegularFile;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.language.jvm.tasks.ProcessResources;
import org.gradle.util.GradleVersion;
import pl.project13.core.CommitIdPropertiesOutputFormat;
import pl.project13.core.GitCommitIdExecutionException;
import pl.project13.core.util.GenericFileManager;
import pl.project13.core.util.GitDirLocator;
import pl.project13.core.util.GitDirectories;

/**
 * The GitCommitIdPlugin or also known as git-commit-id-gradle-plugin is a plugin
 * allows you to generate various information about your git repository
 * and include the generated information in your final product (e.g. java artifacts).
 * For most users the most relevant is likely the git version
 * from which the project was built from. If such information is included
 * a project can move closer to the goal of achieving a
 * <a href="https://reproducible-builds.org/docs/definition/">reproducible build</a>.
 *
 *
 * <h2>Usage</h2>
 * To make use of the plugin you must apply the plugin in your `build.gradle` as mentioned in the
 * <a href="https://docs.gradle.org/current/userguide/plugins.html#sec:plugins_block">gradle documentation</a>:
 *
 * <pre>
 * plugins {
 *     id 'java'
 *     id 'io.github.git-commit-id.git-commit-id-gradle-plugin'
 * }
 * </pre>
 * or if you want to use a specific version of the plugin via:
 * <pre>
 * plugins {
 *     id 'java'
 *     id 'io.github.git-commit-id.git-commit-id-gradle-plugin' version 'MAJOR.MINOR.PATCH'
 * }
 * </pre>
 *
 * <p>This plugin follows the <a href="https://semver.org/">Semantic Versioning</a> that roughly can be
 * summarized as a version number {@code MAJOR.MINOR.PATCH}, increment the:
 * <ul>
 *     <li>{@code MAJOR} version when you make incompatible API changes</li>
 *     <li>{@code MINOR} version when you add functionality in a backwards compatible manner</li>
 *     <li>{@code PATCH} version when you make backwards compatible bug fixes</li>
 * </ul>
 *
 * <h2>Configuration</h2>
 * Refer to the {@link GitCommitIdPluginExtension} class in the API documentation.
 * If you are interested in the task that generates the actual information refer
 * to {@link GitCommitIdPluginGenerationTask}.
 */
public class GitCommitIdPlugin implements Plugin<Project> {
    private static final class PropertyExposingClosure extends Closure<String> {
        private final Provider<RegularFile> outputFile;
        private final Provider<CommitIdPropertiesOutputFormat> outputFormat;

        public PropertyExposingClosure(
                Object owner,
                Provider<RegularFile> outputFile,
                Provider<CommitIdPropertiesOutputFormat> outputFormat) {
            super(owner, owner);
            this.outputFile = outputFile;
            this.outputFormat = outputFormat;
        }

        @Override
        public String toString() {
            StringBuilder s = new StringBuilder();
            for (Map.Entry<Object, Object> e : getProps().entrySet()) {
                s.append(e.getValue());
                s.append(":");
                s.append(e.getKey());
                s.append(",");
            }
            return s.toString();
        }

        private Properties getProps() {
            try {
                RegularFile output = outputFile.getOrNull();
                if (output == null || !output.getAsFile().exists()) {
                    // Return empty properties during configuration phase
                    // when file hasn't been generated yet
                    return new Properties();
                }
                final Properties p = GenericFileManager.readPropertiesAsUtf8(
                    outputFormat.get(),
                    output.getAsFile()
                );
                return p;
            } catch (GitCommitIdExecutionException e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public Object getProperty(String property) {
            return getProps().get(property);
        }

        public String doCall() {
            return toString();
        }

        public String doCall(Object obj) {
            return toString();
        }

        public String doCall(String property) {
            return (String) getProps().get(property);
        }

        // Do NOT IMPLEMENT!
        // https://issues.apache.org/jira/browse/GROOVY-1665
        // public String doCall(Object obj1, Object obj2) {
        // }
        public String get(String property) {
            return (String) getProps().get(property);
        }

        public String get(String property, String defaultString) {
            return (String) getProps().getOrDefault(property, defaultString);
        }
    }

    /**
     * Creates a {@link Provider} that determines on every build if the repository is dirty.
     * Gradle 6.1+ supports a {@code ValueSource}, which also gets re-computed when the
     * configuration cache is used. Older versions of gradle (that do not support the
     * configuration cache) fall back to a plain provider.
     */
    private static Provider<Boolean> createRepositoryDirtyProvider(
            Project project,
            DirectoryProperty dotGitDirectory,
            Provider<Boolean> includeUntracked) {
        if (GradleVersion.current().compareTo(GradleVersion.version("6.1")) >= 0) {
            return GitDirtyStateValueSourceFactory.create(
                project, dotGitDirectory, includeUntracked);
        }
        return project.provider(() -> GitDirtyState.isDirty(
            dotGitDirectory.get().getAsFile(), includeUntracked.get()));
    }

    /**
     * Looks up the git directories of a project in the same way as git-commit-id-plugin-core does
     * (this also covers submodules and linked worktrees).
     *
     * @param projectDirectory the directory to start the search for a {@code .git} from
     * @param dotGit the {@code .git} directory (or file) that should be used, if it exists
     * @return the git directories or {@code null} if no git directory could be found
     */
    @Nullable
    static GitDirectories lookupGitDirectories(File projectDirectory, File dotGit) {
        try {
            return new GitDirLocator(projectDirectory, false, false).lookupGitDirectories(dotGit);
        } catch (GitCommitIdExecutionException e) {
            return null;
        }
    }

    /**
     * Creates a {@link Provider} for an environment variable. Gradle 6.1+ supports
     * {@code ProviderFactory#environmentVariable} which is tracked by the configuration cache,
     * older versions of gradle (that do not support the configuration cache) fall back to a
     * plain provider.
     */
    private static Provider<String> environmentVariable(Project project, String name) {
        if (GradleVersion.current().compareTo(GradleVersion.version("6.1")) >= 0) {
            return project.getProviders().environmentVariable(name);
        }
        return project.provider(() -> System.getenv(name));
    }

    /**
     * Apply this plugin to the given target project.
     *
     * @param project The target project
     */
    public void apply(Project project) {
        // gitCommitId
        var extension = project.getExtensions().create(
            GitCommitIdPluginExtension.NAME,
            GitCommitIdPluginExtension.class);
        // gitCommitId -> outputSettings
        final GitCommitIdPluginOutputSettingsExtension outputSettings =
            ((ExtensionAware) extension).getExtensions().create(
                GitCommitIdPluginOutputSettingsExtension.NAME,
                GitCommitIdPluginOutputSettingsExtension.class);
        // gitCommitId -> gitSettings
        final GitCommitIdPluginGitSettingsExtension gitSettings =
            ((ExtensionAware) extension).getExtensions().create(
                GitCommitIdPluginGitSettingsExtension.NAME,
                GitCommitIdPluginGitSettingsExtension.class);
        // gitCommitId -> formatSettings
        final GitCommitIdPluginFormatSettingsExtension formatSettings =
            ((ExtensionAware) extension).getExtensions().create(
                GitCommitIdPluginFormatSettingsExtension.NAME,
                GitCommitIdPluginFormatSettingsExtension.class);
        // gitCommitId -> filterSettings
        final GitCommitIdPluginFilterSettingsExtension filterSettings =
            ((ExtensionAware) extension).getExtensions().create(
                GitCommitIdPluginFilterSettingsExtension.NAME,
                GitCommitIdPluginFilterSettingsExtension.class);
        // By default use the SOURCE_DATE_EPOCH (if set) for reproducible builds
        extension.getReproducibleBuildOutputTimestamp().convention(
            environmentVariable(project, "SOURCE_DATE_EPOCH"));
        // By default search the project directory and its parents for the .git
        // (e.g. a subproject of a multi-project build)
        final File defaultDotGit = new File(project.getProjectDir().getAbsoluteFile(), ".git");
        final GitDirectories projectGitDirectories =
            lookupGitDirectories(project.getProjectDir(), defaultDotGit);
        gitSettings.getDotGitDirectory().convention(
            project.getLayout().getProjectDirectory().dir(
                (projectGitDirectories != null
                    ? projectGitDirectories.getDotGit() : defaultDotGit).getAbsolutePath()));
        // Task
        // All settings are wired into the task during configuration, the task must not access the
        // project (or the extensions) during execution to stay compatible with the configuration
        // cache.
        final Provider<Boolean> skip = extension.getSkip();
        TaskProvider<GitCommitIdPluginGenerationTask> taskProvider = project.getTasks().register(
            GitCommitIdPluginGenerationTask.NAME,
            GitCommitIdPluginGenerationTask.class,
            task -> {
                task.onlyIf(ignore -> !skip.get());
                task.getDotGitDirectory().set(gitSettings.getDotGitDirectory());
                // Only the files that determine the current commit and the tags are considered
                // as input. Other changes in the git directory (e.g. the index or the logs)
                // should not cause the task to re-run.
                final DirectoryProperty dotGitDirectory = gitSettings.getDotGitDirectory();
                task.getGitReferenceFiles().from((Callable<List<FileTree>>) () -> {
                    File dotGit = dotGitDirectory.get().getAsFile();
                    GitDirectories gitDirectories =
                        lookupGitDirectories(dotGit.getParentFile(), dotGit);
                    if (gitDirectories == null) {
                        return Collections.emptyList();
                    }
                    // for a linked worktree the HEAD is worktree specific,
                    // while the refs are shared with the main working tree
                    return Arrays.asList(
                        project.fileTree(gitDirectories.getGitDir(),
                            tree -> tree.include("HEAD")),
                        project.fileTree(gitDirectories.getCommonDir(), tree -> tree.include(
                            "packed-refs", "refs/heads/**", "refs/tags/**")));
                });
                task.getOutput().set(outputSettings.getOutputFile());
                task.getVerbose().set(extension.getVerbose());
                task.getPropertyPrefix().set(formatSettings.getPropertyPrefix());
                task.getDateFormat().set(formatSettings.getDateFormat());
                task.getDateFormatTimeZone().set(formatSettings.getDateFormatTimeZone());
                task.getExcludeProperties().set(filterSettings.getExcludeProperties());
                task.getIncludeOnlyProperties().set(filterSettings.getIncludeOnlyProperties());
                task.getShouldUseNativeGit().set(gitSettings.getShouldUseNativeGit());
                task.getNativeGitTimeoutInMs().set(gitSettings.getNativeGitTimeoutInMs());
                task.getAbbrevLength().set(gitSettings.getAbbrevLength());
                task.getGitDescribeConfig().set(gitSettings.getGitDescribeConfig());
                task.getShouldUseBranchNameFromBuildEnvironment().set(
                    gitSettings.getShouldUseBranchNameFromBuildEnvironment());
                task.getShouldStayOffline().set(gitSettings.getShouldStayOffline());
                task.getEvaluateOnCommit().set(gitSettings.getEvaluateOnCommit());
                task.getShouldFailOnNoGitDirectory().set(
                    gitSettings.getShouldFailOnNoGitDirectory());
                task.getOutputFormat().set(outputSettings.getOutputFormat());
                task.getShouldEscapedUnicodeForPropertiesOutput().set(
                    outputSettings.getShouldEscapedUnicodeForPropertiesOutput());
                task.getProjectName().set(project.getName());
                task.getProjectVersion().set(
                    project.provider(() -> String.valueOf(project.getVersion())));
                task.getProjectBaseDir().set(project.getRootDir());
                task.getReproducibleBuildOutputTimestamp().set(
                    extension.getReproducibleBuildOutputTimestamp());
                task.getRepositoryDirty().set(
                    createRepositoryDirtyProvider(project, dotGitDirectory,
                        gitSettings.getShouldUseNativeGit()));
            });

        // React to external plugins (the java plugin might be applied later or not at all)
        // See https://docs.gradle.org/current/userguide/implementing_gradle_plugins.html#reacting_to_plugins
        project.getPlugins().withType(JavaPlugin.class, javaPlugin -> {
            project.getTasks().named(JavaPlugin.CLASSES_TASK_NAME).configure(
                classesTask -> classesTask.dependsOn(taskProvider));

            // Configure processResources to include the generated git.properties
            // in the resources (and hence in the jar)
            project.getTasks().withType(ProcessResources.class)
                .named(JavaPlugin.PROCESS_RESOURCES_TASK_NAME)
                .configure(processResourcesTask -> {
                    processResourcesTask.dependsOn(taskProvider);
                    processResourcesTask.from((Callable<File>) () ->
                        taskProvider.get().getOutput().get().getAsFile());
                });
        });

        // Expose the generated properties
        // (without creating the task, which is only needed when it gets executed)
        project.getExtensions().getExtraProperties().set("gitProperties",
            new PropertyExposingClosure(
                this, outputSettings.getOutputFile(), outputSettings.getOutputFormat()));
    }
}
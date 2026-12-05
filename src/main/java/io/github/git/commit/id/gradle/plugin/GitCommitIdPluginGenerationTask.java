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
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import pl.project13.core.CommitIdGenerationMode;
import pl.project13.core.CommitIdPropertiesOutputFormat;
import pl.project13.core.GitCommitIdExecutionException;
import pl.project13.core.GitCommitIdPlugin;
import pl.project13.core.git.GitDescribeConfig;
import pl.project13.core.log.LogInterface;
import pl.project13.core.util.BuildFileChangeListener;

/**
 * The task that generates the "git" information.
 * If you wish to change any configuration you may refer to the
 * {@link GitCommitIdPluginExtension} class in the API documentation.
 * If you are interested in the plugin itself you may refer to {@link GitCommitIdPlugin}.
 *
 * <p>All settings are wired from the {@link GitCommitIdPluginExtension} into the properties of
 * this task when the task is configured (see
 * {@link io.github.git.commit.id.gradle.plugin.GitCommitIdPlugin}). The task itself never accesses
 * the {@code Project} during execution, which keeps it compatible with the configuration cache.
 *
 * <p>The task is considered "up-to-date" unless
 * <ul>
 *   <li>the git references change (a new commit, a branch switch, a new or moved tag),</li>
 *   <li>the repository changes from clean to dirty or vice versa,</li>
 *   <li>any of the plugin settings, the project name or the project version change, or</li>
 *   <li>the generated output file was modified or deleted.</li>
 * </ul>
 * Further changes in an already dirty working tree or the git index (e.g. {@code git add}) on
 * purpose do not trigger a re-run.
 */
@CacheableTask
public class GitCommitIdPluginGenerationTask extends DefaultTask {
    /**
     * Name of the task how it's made available to the end-user's
     * task execution graph.
     */
    public static final String NAME = "gitCommitIdGenerationTask";
    public static final String PLUGIN_EXECUTION_MESSAGE =
        "Executing GitCommitIdPlugin to gather relevant properties";

    private final DirectoryProperty dotGitDirectory;
    private final ConfigurableFileCollection gitReferenceFiles;
    private final RegularFileProperty output;
    private final Property<Boolean> verbose;
    private final Property<String> propertyPrefix;
    private final Property<String> dateFormat;
    private final Property<String> dateFormatTimeZone;
    private final ListProperty<String> excludeProperties;
    private final ListProperty<String> includeOnlyProperties;
    private final Property<Boolean> shouldUseNativeGit;
    private final Property<Long> nativeGitTimeoutInMs;
    private final Property<Integer> abbrevLength;
    private final Property<GitDescribeConfig> gitDescribeConfig;
    private final Property<Boolean> shouldUseBranchNameFromBuildEnvironment;
    private final Property<Boolean> shouldStayOffline;
    private final Property<String> evaluateOnCommit;
    private final Property<Boolean> shouldFailOnNoGitDirectory;
    private final Property<CommitIdPropertiesOutputFormat> outputFormat;
    private final Property<Boolean> shouldEscapedUnicodeForPropertiesOutput;
    private final Property<String> projectName;
    private final Property<String> projectVersion;
    private final DirectoryProperty projectBaseDir;
    private final Property<Boolean> repositoryDirty;
    private final Property<String> reproducibleBuildOutputTimestamp;

    /**
     * Creates the task and its (still unset) properties.
     */
    public GitCommitIdPluginGenerationTask() {
        ObjectFactory objects = getProject().getObjects();
        this.dotGitDirectory = objects.directoryProperty();
        this.gitReferenceFiles = objects.fileCollection();
        this.output = objects.fileProperty();
        this.verbose = objects.property(Boolean.class);
        this.propertyPrefix = objects.property(String.class);
        this.dateFormat = objects.property(String.class);
        this.dateFormatTimeZone = objects.property(String.class);
        this.excludeProperties = objects.listProperty(String.class);
        this.includeOnlyProperties = objects.listProperty(String.class);
        this.shouldUseNativeGit = objects.property(Boolean.class);
        this.nativeGitTimeoutInMs = objects.property(Long.class);
        this.abbrevLength = objects.property(Integer.class);
        this.gitDescribeConfig = objects.property(GitDescribeConfig.class);
        this.shouldUseBranchNameFromBuildEnvironment = objects.property(Boolean.class);
        this.shouldStayOffline = objects.property(Boolean.class);
        this.evaluateOnCommit = objects.property(String.class);
        this.shouldFailOnNoGitDirectory = objects.property(Boolean.class);
        this.outputFormat = objects.property(CommitIdPropertiesOutputFormat.class);
        this.shouldEscapedUnicodeForPropertiesOutput = objects.property(Boolean.class);
        this.projectName = objects.property(String.class);
        this.projectVersion = objects.property(String.class);
        this.projectBaseDir = objects.directoryProperty();
        this.repositoryDirty = objects.property(Boolean.class);
        this.reproducibleBuildOutputTimestamp = objects.property(String.class);
    }

    /**
     * The git directory that shall be used to generate the "git" information.
     * Not an input by itself, since any change in it (e.g. the index or the logs) would cause the
     * task to re-run; see {@link #getGitReferenceFiles()} for what is considered as input.
     *
     * @return The git directory
     */
    @Internal
    public DirectoryProperty getDotGitDirectory() {
        return dotGitDirectory;
    }

    /**
     * The files within the git directory that determine the current commit and the tags,
     * i.e. {@code HEAD}, {@code packed-refs}, {@code refs/heads/**} and {@code refs/tags/**}.
     * The input is used by gradle to determine if the task is "up-to-date" or needs to re-run.
     *
     * @return The git reference files
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public ConfigurableFileCollection getGitReferenceFiles() {
        return gitReferenceFiles;
    }

    /**
     * The plugin allows to generate a "properties" file. For gradle's "up-to-date" checks
     * we need to specify it as output.
     *
     * @return The "properties" file that is used to store the generated properties.
     */
    @OutputFile
    public RegularFileProperty getOutput() {
        return output;
    }

    /**
     * See {@link GitCommitIdPluginExtension#getVerbose()}.
     *
     * @return whether the plugin should log verbose
     */
    @Internal
    public Property<Boolean> getVerbose() {
        return verbose;
    }

    /**
     * See {@link GitCommitIdPluginFormatSettingsExtension#getPropertyPrefix()}.
     *
     * @return the property prefix
     */
    @Input
    public Property<String> getPropertyPrefix() {
        return propertyPrefix;
    }

    /**
     * See {@link GitCommitIdPluginFormatSettingsExtension#getDateFormat()}.
     *
     * @return the date format
     */
    @Input
    public Property<String> getDateFormat() {
        return dateFormat;
    }

    /**
     * See {@link GitCommitIdPluginFormatSettingsExtension#getDateFormatTimeZone()}.
     *
     * @return the time zone of the date format
     */
    @Input
    public Property<String> getDateFormatTimeZone() {
        return dateFormatTimeZone;
    }

    /**
     * See {@link GitCommitIdPluginFilterSettingsExtension#getExcludeProperties()}.
     *
     * @return the properties to exclude
     */
    @Input
    public ListProperty<String> getExcludeProperties() {
        return excludeProperties;
    }

    /**
     * See {@link GitCommitIdPluginFilterSettingsExtension#getIncludeOnlyProperties()}.
     *
     * @return the properties to include only
     */
    @Input
    public ListProperty<String> getIncludeOnlyProperties() {
        return includeOnlyProperties;
    }

    /**
     * See {@link GitCommitIdPluginGitSettingsExtension#getShouldUseNativeGit()}.
     *
     * @return whether the native git executable should be used
     */
    @Input
    public Property<Boolean> getShouldUseNativeGit() {
        return shouldUseNativeGit;
    }

    /**
     * See {@link GitCommitIdPluginGitSettingsExtension#getNativeGitTimeoutInMs()}.
     *
     * @return the timeout for the native git executable
     */
    @Internal
    public Property<Long> getNativeGitTimeoutInMs() {
        return nativeGitTimeoutInMs;
    }

    /**
     * See {@link GitCommitIdPluginGitSettingsExtension#getAbbrevLength()}.
     *
     * @return the length of the abbreviated commit id
     */
    @Input
    public Property<Integer> getAbbrevLength() {
        return abbrevLength;
    }

    /**
     * See {@link GitCommitIdPluginGitSettingsExtension#getGitDescribeConfig()}.
     *
     * @return the git describe configuration
     */
    @Internal
    public Property<GitDescribeConfig> getGitDescribeConfig() {
        return gitDescribeConfig;
    }

    /**
     * The {@link GitDescribeConfig} is not {@code Serializable}, hence its string representation
     * is used as input for gradle's "up-to-date" checks.
     *
     * @return the string representation of {@link #getGitDescribeConfig()}
     */
    @Input
    public Provider<String> getGitDescribeConfigAsString() {
        return gitDescribeConfig.map(GitDescribeConfig::toString);
    }

    /**
     * See
     * {@link GitCommitIdPluginGitSettingsExtension#getShouldUseBranchNameFromBuildEnvironment()}.
     *
     * @return whether the branch name should be taken from the build environment
     */
    @Input
    public Property<Boolean> getShouldUseBranchNameFromBuildEnvironment() {
        return shouldUseBranchNameFromBuildEnvironment;
    }

    /**
     * See {@link GitCommitIdPluginGitSettingsExtension#getShouldStayOffline()}.
     *
     * @return whether the plugin should stay offline
     */
    @Input
    public Property<Boolean> getShouldStayOffline() {
        return shouldStayOffline;
    }

    /**
     * See {@link GitCommitIdPluginGitSettingsExtension#getEvaluateOnCommit()}.
     *
     * @return the commit the information should be gathered for
     */
    @Input
    public Property<String> getEvaluateOnCommit() {
        return evaluateOnCommit;
    }

    /**
     * See {@link GitCommitIdPluginGitSettingsExtension#getShouldFailOnNoGitDirectory()}.
     *
     * @return whether the plugin should fail when no git directory is found
     */
    @Input
    public Property<Boolean> getShouldFailOnNoGitDirectory() {
        return shouldFailOnNoGitDirectory;
    }

    /**
     * See {@link GitCommitIdPluginOutputSettingsExtension#getOutputFormat()}.
     *
     * @return the format of the generated file
     */
    @Input
    public Property<CommitIdPropertiesOutputFormat> getOutputFormat() {
        return outputFormat;
    }

    /**
     * See {@code shouldEscapedUnicodeForPropertiesOutput} of
     * {@link GitCommitIdPluginOutputSettingsExtension}.
     *
     * @return whether unicode should be escaped in the generated properties file
     */
    @Input
    public Property<Boolean> getShouldEscapedUnicodeForPropertiesOutput() {
        return shouldEscapedUnicodeForPropertiesOutput;
    }

    /**
     * The name of the project.
     *
     * @return the name of the project
     */
    @Input
    public Property<String> getProjectName() {
        return projectName;
    }

    /**
     * The version of the project.
     *
     * @return the version of the project
     */
    @Input
    @Optional
    public Property<String> getProjectVersion() {
        return projectVersion;
    }

    /**
     * The root directory of the project.
     *
     * @return the root directory of the project
     */
    @Internal
    public DirectoryProperty getProjectBaseDir() {
        return projectBaseDir;
    }

    /**
     * If the repository currently has uncommitted changes. It is re-computed on every build and
     * makes sure the task re-runs when the repository changes from clean to dirty (or vice versa),
     * so that the generated {@code git.dirty} property does not get stale. Further changes in an
     * already dirty working tree do not cause a re-run.
     *
     * @return If the repository currently has uncommitted changes
     */
    @Input
    public Property<Boolean> getRepositoryDirty() {
        return repositoryDirty;
    }

    /**
     * See {@link GitCommitIdPluginExtension#getReproducibleBuildOutputTimestamp()}.
     *
     * @return the timestamp for reproducible builds
     */
    @Input
    @Optional
    public Property<String> getReproducibleBuildOutputTimestamp() {
        return reproducibleBuildOutputTimestamp;
    }

    /**
     * The task action that ties it all together and runs the underlying logic of gathering the data
     * and exporting it to the relevant locations.
     */
    @TaskAction
    public void runTheTask() {
        runThePlugin();
    }

    private void runThePlugin() {
        getLogger().debug(PLUGIN_EXECUTION_MESSAGE);
        boolean isVerbose = verbose.get();
        final LogInterface log = new LogInterface() {
            @Override
            public void debug(String msg) {
                if (isVerbose) {
                    getLogger().debug(msg);
                }
            }

            @Override
            public void info(String msg) {
                if (isVerbose) {
                    getLogger().info(msg);
                }
            }

            @Override
            public void warn(String msg) {
                if (isVerbose) {
                    getLogger().warn(msg);
                }
            }

            @Override
            public void error(String msg) {
                if (isVerbose) {
                    getLogger().error(msg);
                }
            }

            @Override
            public void error(String msg, Throwable t) {
                if (isVerbose) {
                    getLogger().error(msg, t);
                }
            }
        };

        final GitCommitIdPlugin.Callback cb = new GitCommitIdPlugin.Callback() {
            @Override
            public Map<String, String> getSystemEnv() {
                return System.getenv();
            }

            @Override
            public Supplier<String> supplyProjectVersion() {
                return () -> projectVersion.getOrElse("unspecified");
            }

            @Nonnull
            @Override
            public LogInterface getLogInterface() {
                return log;
            }

            @Nonnull
            @Override
            public String getDateFormat() {
                return dateFormat.get();
            }

            @Nonnull
            @Override
            public String getDateFormatTimeZone() {
                return dateFormatTimeZone.get();
            }

            @Nonnull
            @Override
            public String getPrefixDot() {
                String trimmedPrefix = propertyPrefix.get().trim();
                return trimmedPrefix.equals("") ? "" : trimmedPrefix + ".";
            }

            @Override
            public List<String> getExcludeProperties() {
                return excludeProperties.get();
            }

            @Override
            public List<String> getIncludeOnlyProperties() {
                return includeOnlyProperties.get();
            }

            @Nullable
            @Override
            public Date getReproducibleBuildOutputTimestamp() throws GitCommitIdExecutionException {
                // null means the current time is used
                return OutputTimestamps.parse(reproducibleBuildOutputTimestamp.getOrNull());
            }

            @Override
            public boolean useNativeGit() {
                return shouldUseNativeGit.get();
            }

            @Override
            public long getNativeGitTimeoutInMs() {
                return nativeGitTimeoutInMs.get();
            }

            @Override
            public int getAbbrevLength() {
                return abbrevLength.get();
            }

            @Override
            public GitDescribeConfig getGitDescribe() {
                return gitDescribeConfig.get();
            }

            @Override
            public CommitIdGenerationMode getCommitIdGenerationMode() {
                return CommitIdGenerationMode.FULL;
            }

            @Override
            public boolean getUseBranchNameFromBuildEnvironment() {
                return shouldUseBranchNameFromBuildEnvironment.get();
            }

            @Override
            public boolean isOffline() {
                return shouldStayOffline.get();
            }

            @Override
            public String getEvaluateOnCommit() {
                return evaluateOnCommit.get();
            }

            @Override
            public File getDotGitDirectory() {
                return dotGitDirectory.get().getAsFile();
            }

            @Override
            public boolean shouldGenerateGitPropertiesFile() {
                // This plugin currently relies on the fact that the
                // output properties file was generated.
                // Otherwise, the properties are not exposed as
                // extra project properties via the PropertyExposingClosure.
                return true;
            }

            @Override
            public void performPublishToAllSystemEnvironments(Properties properties) {
                // TODO
            }

            @Override
            public void performPropertiesReplacement(Properties properties) {
                // TODO
            }

            @Override
            public CommitIdPropertiesOutputFormat getPropertiesOutputFormat() {
                return outputFormat.get();
            }

            @Override
            public BuildFileChangeListener getBuildFileChangeListener() {
                return file -> {
                    // TODO
                };
            }

            @Override
            public String getProjectName() {
                return projectName.get();
            }

            @Override
            public File getProjectBaseDir() {
                return projectBaseDir.get().getAsFile();
            }

            @Override
            public File getGenerateGitPropertiesFile() {
                return output.get().getAsFile();
            }

            @Override
            public Charset getPropertiesSourceCharset() {
                // Always use UTF-8 (independent of the platform encoding), which is also what is
                // used to read the generated file (see GitCommitIdPlugin.PropertyExposingClosure)
                return StandardCharsets.UTF_8;
            }

            @Override
            public boolean shouldPropertiesEscapeUnicode() {
                return shouldEscapedUnicodeForPropertiesOutput.get();
            }

            @Override
            public boolean shouldFailOnNoGitDirectory() {
                return shouldFailOnNoGitDirectory.get();
            }

            @Override
            public boolean isPerModuleVersions() {
                // TODO
                return false;
            }
        };

        try {
            Properties properties = new Properties();
            pl.project13.core.GitCommitIdPlugin.runPlugin(cb, properties);
        } catch (GitCommitIdExecutionException e) {
            throw new RuntimeException(e);
        }
    }
}

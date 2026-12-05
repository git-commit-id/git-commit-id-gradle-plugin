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

import javax.inject.Inject;
import org.gradle.api.provider.Property;

/**
 * The {@link GitCommitIdPlugin} comes with a sensible set of default configurations and settings.
 * However, there might be cases where a default doesn't fit your project needs.
 * Gradle allows user to configure with
 * <a href="https://docs.gradle.org/current/userguide/implementing_gradle_plugins.html#modeling_dsl_like_apis">Modeling DSL-like APIs</a>.
 * Perhaps one additional item you need to know about configuration is that the
 * {@link GitCommitIdPlugin} makes use of gradle's
 * <a href="https://docs.gradle.org/current/userguide/lazy_configuration.html">Lazy Configuration</a>
 * which is gradle's way to manage growing build complexity.
 *
 * <p>This Extension exposes all configuration options for the
 * {@link GitCommitIdPlugin} as extension.
 * If you are interested in the task that generates the actual information refer to
 * {@link GitCommitIdPluginGenerationTask}.
 *
 * <p>In short the plugin can be configured by adding a block like this
 * to your {@code build.gradle}:
 * <pre>
 * gitCommitId {
 *     skip.set(false)
 * }
 * </pre>
 */
public abstract class GitCommitIdPluginExtension {
    /**
     * Name of the extension how it's made available to the end-user as
     * DSL like configuration in the {@code build.gradle}:
     * <pre>
     * gitCommitId {
     *     skip.set(false)
     * }
     * </pre>.
     */
    public static final String NAME = "gitCommitId";

    /**
     * Configuration option to enable or disable more verbose information during the
     * execution of the plugin.
     * To enable such more debugging messages, set this to {@code true}.
     * By default, this setting is disabled (set to {@code false}).
     */
    public abstract Property<Boolean> getVerbose();

    /**
     * Allows to configure to skip the execution of the {@link GitCommitIdPluginGenerationTask}
     * that will generate the information you have requested from this plugin.
     *
     * <p>By default this is set to {@code false}.
     */
    public abstract Property<Boolean> getSkip();

    /**
     * Timestamp for reproducible builds
     * (see <a href="https://reproducible-builds.org/">reproducible-builds.org</a>).
     * If set, it is used as {@code git.build.time} instead of the current time, so that the
     * generated output does not change between builds of the same commit.
     *
     * <p>The value is either the number of seconds since the epoch (like
     * <a href="https://reproducible-builds.org/docs/source-date-epoch/">SOURCE_DATE_EPOCH</a>)
     * or an ISO 8601 timestamp (e.g. {@code 2026-12-05T10:00:00Z} or
     * {@code 2026-12-05T10:00:00+01:00}).
     *
     * <p>By default, the value of the {@code SOURCE_DATE_EPOCH} environment variable is used,
     * if it is set. Otherwise, the current time is used.
     */
    public abstract Property<String> getReproducibleBuildOutputTimestamp();

    /**
     * Setup the default values / conventions for the GitCommitIdPluginExtension.
     *
     * <p>This extension provides basic configuration options. For more advanced settings,
     * refer to the following nested extensions:
     *
     * <ul>
     *   <li>{@link GitCommitIdPluginGitSettingsExtension} - Configure git repository settings:
     *     <ul>
     *       <li>.git directory location</li>
     *       <li>git describe options</li>
     *       <li>native git usage</li>
     *       <li>abbrev length</li>
     *       <li>offline mode</li>
     *     </ul>
     *   </li>
     *   <li>{@link GitCommitIdPluginFormatSettingsExtension} - Configure property formatting:
     *     <ul>
     *       <li>property prefix</li>
     *       <li>date format</li>
     *       <li>timezone for generated properties</li>
     *     </ul>
     *   </li>
     *   <li>{@link GitCommitIdPluginOutputSettingsExtension} - Configure output file generation:
     *     <ul>
     *       <li>output file location</li>
     *       <li>format (JSON or properties)</li>
     *       <li>unicode escaping</li>
     *     </ul>
     *   </li>
     *   <li>{@link GitCommitIdPluginFilterSettingsExtension} - Configure property filtering:
     *     <ul>
     *       <li>include specific properties</li>
     *       <li>exclude specific properties</li>
     *     </ul>
     *   </li>
     * </ul>
     */
    @Inject
    public GitCommitIdPluginExtension() {
        // injectAllReactorProjects
        getVerbose().convention(false);
        // skipPoms
        getSkip().convention(false);
        // commitIdGenerationMode
        // replacementProperties
        // injectIntoSysProperties
    }
}

package io.github.git.commit.id.gradle.plugin

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import pl.project13.core.CommitIdPropertiesOutputFormat
import pl.project13.core.util.GenericFileManager

import java.util.zip.ZipFile

class GradleIntegrationTest extends AbstractGradleTest {
    private GradleRunner createRunner(
            File projectDir,
            List<String> extraArgs=Collections.emptyList()) {
        GradleRunner.create()
                .withPluginClasspath()
                .withArguments(
                        ":${GitCommitIdPluginGenerationTask.NAME}", "--stacktrace", "--debug",
                        *extraArgs
                )
                .withProjectDir(projectDir)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    void pluginCanBeSkippedByConfiguration(boolean shouldSkip) {
        given: "a dummy project"
        def projectDir = temporaryFolder

        new File(projectDir, "build.gradle").withWriterAppend("UTF-8") {
            it.write(
                    """
                    ${GitCommitIdPluginExtension.NAME} {
                        skip.set($shouldSkip)
                    }
                    """.stripIndent()
            )
        }

        when: "running the plugin"
        def runner = createRunner(projectDir)

        then: "the execution should be successfull"
        def result = runner.build()
        assertTaskOutcome(result, shouldSkip ? TaskOutcome.SKIPPED : TaskOutcome.SUCCESS)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "id('io.github.git-commit-id.git-commit-id-gradle-plugin')\n    id('java')",
        "id('io.github.git-commit-id.git-commit-id-gradle-plugin')"
    ])
    void pluginShouldWorkIndependentOfTheJavaPlugin(String plugins) {
        given: "a dummy project that applies the java plugin after this plugin or not at all"
        def projectDir = temporaryFolder
        new File(projectDir, "build.gradle").text = """
            plugins {
                ${plugins}
            }
        """.stripIndent()

        when: "running the build"
        def runner = GradleRunner.create()
                .withPluginClasspath()
                .withArguments(plugins.contains("java") ? "classes" : GitCommitIdPluginGenerationTask.NAME)
                .withProjectDir(projectDir)

        then: "the plugin should be executed"
        assertTaskOutcome(runner.build(), TaskOutcome.SUCCESS)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "id('io.github.git-commit-id.git-commit-id-gradle-plugin')\n    id('java')",
        "id('io.github.git-commit-id.git-commit-id-gradle-plugin')"
    ])
    void theTaskShouldNotBeCreatedWhenItIsNotNeeded(String plugins) {
        given: "a dummy project that reports every task that gets created"
        def projectDir = temporaryFolder
        def marker = "==============CREATED-TASK=============="
        new File(projectDir, "build.gradle").text = """
            plugins {
                ${plugins}
            }
            tasks.configureEach { println("${marker}" + it.name) }
        """.stripIndent()

        when: "running a build that does not need the plugin"
        def runner = GradleRunner.create()
                .withPluginClasspath()
                .withArguments("help")
                .withProjectDir(projectDir)
        def result = runner.build()

        then: "the task of the plugin should not be created"
        Assertions.assertFalse(
                result.output.contains("${marker}${GitCommitIdPluginGenerationTask.NAME}"),
                result.output)

        and: "the build should still report other created tasks (to verify the test setup)"
        Assertions.assertTrue(result.output.contains("${marker}help"), result.output)
    }

    @Test
    void generatedPropertiesShouldBePartOfTheJar() {
        given: "a dummy java project"
        def projectDir = temporaryFolder

        when: "building the jar"
        def runner = GradleRunner.create()
                .withPluginClasspath()
                .withArguments("jar")
                .withProjectDir(projectDir)
        def result = runner.build()

        then: "the plugin should be executed"
        assertTaskOutcome(result, TaskOutcome.SUCCESS)

        and: "the jar should contain the generated properties"
        def jars = new File(projectDir, "build/libs").listFiles()
        Assertions.assertEquals(1, jars?.length, "Expected exactly one jar in build/libs")
        try (def jar = new ZipFile(jars[0])) {
            def entry = jar.getEntry("git.properties")
            Assertions.assertNotNull(entry, "git.properties is missing in ${jars[0]}")
            def props = new Properties()
            jar.getInputStream(entry).withCloseable { props.load(it) }
            Assertions.assertEquals(getAbbrevCommit(projectDir), props.getProperty("git.commit.id.abbrev"))
        }
    }

    @Test
    void subprojectsShouldFindTheGitDirectoryOfTheRootProject() {
        given: "a multi-project build where only the subproject applies the plugin"
        def projectDir = temporaryFolder
        new File(projectDir, "settings.gradle").text = "include 'sub'\n"
        new File(projectDir, "build.gradle").text = ""
        new File(projectDir, "sub").mkdirs()
        new File(projectDir, "sub/build.gradle").text = """
            plugins {
                id('java')
                id('io.github.git-commit-id.git-commit-id-gradle-plugin')
            }
        """.stripIndent()
        runGitAdd(projectDir)
        runGitCommit(projectDir, "multi-project build")
        def taskName = ":sub:${GitCommitIdPluginGenerationTask.NAME}"
        def runner = GradleRunner.create()
                .withPluginClasspath()
                .withArguments(taskName)
                .withProjectDir(projectDir)
        def generated = new File(projectDir, "sub/build/git.properties")

        when: "running the plugin"
        assertTaskOutcome(runner.build(), TaskOutcome.SUCCESS, taskName)

        then: "running it again should not run the plugin again"
        assertTaskOutcome(runner.build(), TaskOutcome.UP_TO_DATE, taskName)

        when: "we add a commit to git"
        new File(projectDir, "README.md") << "Hello World!\n"
        runGitAdd(projectDir, "README.md")
        def commitId = runGitCommit(projectDir, "added readme")

        then: "the plugin should run again and report the new commit"
        assertTaskOutcome(runner.build(), TaskOutcome.SUCCESS, taskName)
        Assertions.assertTrue(generated.readLines().contains("git.commit.id.full=${commitId}".toString()), generated.text)

        when: "a tracked file is changed (the repository becomes dirty)"
        new File(projectDir, "README.md") << "a change\n"

        then: "the plugin should run again and report the repository as dirty"
        assertTaskOutcome(runner.build(), TaskOutcome.SUCCESS, taskName)
        Assertions.assertTrue(generated.readLines().contains("git.dirty=true"), generated.text)
    }

    @Test
    void linkedWorktreesShouldBeSupported() {
        given: "a linked worktree (requires the native git executable)"
        def projectDir = temporaryFolder
        def worktreeDir = new File(projectDir, "linked-worktree")
        Assumptions.assumeTrue(
            runNativeGit(projectDir, "worktree", "add", "-b", "worktree-branch", worktreeDir.absolutePath),
            "native git with worktree support is required")

        and: "the native git executable is used (JGit does not support linked worktrees)"
        // the branch must not be taken from the build environment (e.g. GITHUB_REF on CI)
        new File(worktreeDir, "build.gradle") << """
            gitCommitId {
                gitSettings {
                    shouldUseNativeGit.set(true)
                    shouldUseBranchNameFromBuildEnvironment.set(false)
                }
            }
        """.stripIndent()
        def runner = createRunner(worktreeDir)
        def generated = new File(worktreeDir, "build/git.properties")

        when: "running the plugin in the linked worktree"
        assertPluginExecuted(runner.build())

        then: "it should report the branch of the worktree"
        Assertions.assertTrue(generated.readLines().contains("git.branch=worktree-branch"), generated.text)

        and: "running it again should not run the plugin again"
        assertPluginSkipped(runner.build())

        when: "we add a commit in the worktree"
        new File(worktreeDir, "README.md") << "Hello World!\n"
        Assertions.assertTrue(runNativeGit(worktreeDir, "add", "README.md"))
        Assertions.assertTrue(runNativeGit(worktreeDir,
            "-c", "user.name=JUnitTest", "-c", "user.email=example@example.com",
            "commit", "-m", "added readme"))

        then: "the plugin should run again"
        assertPluginExecuted(runner.build())
        Assertions.assertTrue(generated.readLines().contains("git.commit.message.short=added readme"), generated.text)
    }

    private static boolean runNativeGit(File workingDirectory, String... args) {
        try {
            def process = new ProcessBuilder(["git"] + args.toList())
                    .directory(workingDirectory)
                    .redirectErrorStream(true)
                    .start()
            process.inputStream.text
            return process.waitFor() == 0
        } catch (IOException ignored) {
            return false
        }
    }

    @ParameterizedTest
    @EnumSource(CommitIdPropertiesOutputFormat.class)
    void generatedPropertiesShouldBeWrittenAsUtf8IndependentOfThePlatformEncoding(
            CommitIdPropertiesOutputFormat outputFormat) {
        given: "a commit message with non-ascii characters"
        def projectDir = temporaryFolder
        def message = "\u00dcmlaut \u00e4\u00f6\u00fc \u20ac"
        new File(projectDir, "README.md") << "Hello World!\n"
        runGitAdd(projectDir, "README.md")
        runGitCommit(projectDir, message)

        and: "the configured output format"
        new File(projectDir, "build.gradle") << """
            gitCommitId {
                outputSettings {
                    outputFormat.set(pl.project13.core.CommitIdPropertiesOutputFormat.${outputFormat.name()})
                }
            }
        """.stripIndent()

        and: "gradle runs with a platform encoding other than UTF-8"
        new File(projectDir, "gradle.properties") << "org.gradle.jvmargs=-Dfile.encoding=ISO-8859-1\n"

        when: "running the plugin"
        assertPluginExecuted(createRunner(projectDir).build())

        then: "the generated file should be UTF-8 encoded"
        def generated = new File(projectDir, "build/git.properties")
        def properties = new Properties()
        if (outputFormat == CommitIdPropertiesOutputFormat.PROPERTIES) {
            // git-commit-id-plugin-core (6.2.2) reads the PROPERTIES format as ISO-8859-1,
            // although it writes it as UTF-8, hence read it manually
            generated.withReader("UTF-8") { properties.load(it) }
        } else {
            properties = GenericFileManager.readPropertiesAsUtf8(outputFormat, generated)
        }
        Assertions.assertEquals(message, properties.getProperty("git.commit.message.short"), generated.getText("UTF-8"))
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "configured as seconds since the epoch",
        "configured as ISO 8601 timestamp",
        "SOURCE_DATE_EPOCH environment variable"
    ])
    void reproducibleBuildOutputTimestampShouldBeUsedAsBuildTime(String source) {
        given: "a dummy project that formats dates in UTC"
        def projectDir = temporaryFolder
        def timestamp = ""
        if (source.contains("epoch")) {
            timestamp = "reproducibleBuildOutputTimestamp.set('1700000000')"
        } else if (source.contains("ISO")) {
            timestamp = "reproducibleBuildOutputTimestamp.set('2023-11-14T23:13:20+01:00')"
        }
        new File(projectDir, "build.gradle") << """
            gitCommitId {
                ${timestamp}
                formatSettings {
                    dateFormatTimeZone.set('UTC')
                }
            }
        """.stripIndent()

        when: "running the plugin"
        def runner = createRunner(projectDir)
        if (source.contains("SOURCE_DATE_EPOCH")) {
            runner.withEnvironment(System.getenv() + [SOURCE_DATE_EPOCH: "1700000000"])
        }
        assertPluginExecuted(runner.build())

        then: "the timestamp should be used as build time"
        def generated = new File(projectDir, "build/git.properties")
        Assertions.assertTrue(
            generated.readLines().contains("git.build.time=2023-11-14T22\\:13\\:20+0000"),
            generated.text)
    }

    @Test
    void upToDateChecksShouldWork() {
        given: "a dummy project"
        def projectDir = temporaryFolder

        when: "running the plugin"
        def runner = createRunner(projectDir)

        then: "the execution should run the plugin"
        def result = runner.build()
        assertPluginExecuted(result)

        and: "running it again should not run the plugin again"
        result = runner.build()
        assertPluginSkipped(result)

        when: "we add a commit to git"
        new File(projectDir, "README.md") << """
            Hello World!
        """.stripIndent()
        runGitAdd(projectDir, "README.md")
        runGitCommit(projectDir, "added readme")

        and: "the plugin get's executed again"
        result = runner.build()
        assertPluginExecuted(result)
    }

    @Test
    void onlyChangesOfTheDirtyStateShouldRunThePluginAgain() {
        given: "a dummy project where the plugin already ran"
        def projectDir = temporaryFolder
        def runner = createRunner(projectDir)
        assertPluginExecuted(runner.build())
        def generated = projectDir.toPath().resolve("build/git.properties").toFile()
        Assertions.assertTrue(generated.readLines().contains("git.dirty=false"), generated.text)

        when: "an untracked file is added (which does not make the repository dirty)"
        new File(projectDir, "README.md") << "Hello World!\n"

        then: "the plugin should be up-to-date"
        assertPluginSkipped(runner.build())

        when: "a tracked file is changed (the repository becomes dirty)"
        new File(projectDir, "settings.gradle") << "// a change\n"

        then: "the plugin should run again and report the repository as dirty"
        assertPluginExecuted(runner.build())
        Assertions.assertTrue(generated.readLines().contains("git.dirty=true"), generated.text)

        when: "the already dirty working tree is changed further and added to the git index"
        new File(projectDir, "settings.gradle") << "// another change\n"
        runGitAdd(projectDir, "settings.gradle")

        then: "the plugin should be up-to-date"
        assertPluginSkipped(runner.build())

        when: "the changes are reverted (the repository becomes clean again)"
        try (final Git git = Git.open(projectDir)) {
            git.reset().setMode(ResetCommand.ResetType.HARD).call()
        }

        then: "the plugin should run again and report the repository as clean"
        assertPluginExecuted(runner.build())
        Assertions.assertTrue(generated.readLines().contains("git.dirty=false"), generated.text)
    }

    @Test
    void switchingTheBranchOrAddingATagShouldRunThePluginAgain() {
        given: "a dummy project where the plugin already ran"
        def projectDir = temporaryFolder
        def runner = createRunner(projectDir)
        assertPluginExecuted(runner.build())

        when: "another branch (pointing to the same commit) gets checked out"
        try (final Git git = Git.open(projectDir)) {
            git.checkout().setCreateBranch(true).setName("other-branch").call()
        }

        then: "the plugin should run again"
        assertPluginExecuted(runner.build())
        assertPluginSkipped(runner.build())

        when: "a tag is added"
        try (final Git git = Git.open(projectDir)) {
            git.tag().setName("v1.0").setAnnotated(false).call()
        }

        then: "the plugin should run again"
        assertPluginExecuted(runner.build())
    }

    @Test
    void changingTheConfigurationShouldRunThePluginAgain() {
        given: "a dummy project where the plugin already ran"
        def projectDir = temporaryFolder
        def runner = createRunner(projectDir)
        assertPluginExecuted(runner.build())
        def expectedGenerated = projectDir.toPath().resolve("build/git.properties").toFile()
        Assertions.assertTrue(expectedGenerated.readLines().any { it.startsWith("git.commit.id.abbrev=") })

        when: "the configuration of the plugin changes"
        new File(projectDir, "build.gradle") << """
            gitCommitId {
                formatSettings {
                    propertyPrefix.set("custom")
                }
            }
        """.stripIndent()

        then: "the plugin should run again and use the new configuration"
        assertPluginExecuted(runner.build())
        Assertions.assertTrue(expectedGenerated.readLines().any { it.startsWith("custom.commit.id.abbrev=") })
    }

    @Test
    void configurationCacheShouldWork() {
        given: "a dummy project"
        def projectDir = temporaryFolder

        when: "running the plugin with the configuration cache"
        def runner = createRunner(projectDir, ["--configuration-cache"])

        then: "the execution should run the plugin"
        def result = runner.build()
        assertPluginExecuted(result)

        and: "running it again should reuse the configuration cache and not run the plugin again"
        result = runner.build()
        Assertions.assertTrue(result.output.contains("Reusing configuration cache"), result.output)
        assertPluginSkipped(result)

        when: "we add a commit to git"
        new File(projectDir, "README.md") << "Hello World!\n"
        runGitAdd(projectDir, "README.md")
        runGitCommit(projectDir, "added readme")

        then: "the plugin get's executed again"
        assertPluginExecuted(runner.build())

        when: "a tracked file is changed (the repository becomes dirty)"
        new File(projectDir, "README.md") << "a change\n"

        then: "the configuration cache is reused, but the plugin get's executed again"
        result = runner.build()
        Assertions.assertTrue(result.output.contains("Reusing configuration cache"), result.output)
        assertPluginExecuted(result)
    }

    @Test
    void cachingShouldWork() {
        given: "a dummy project"
        def projectDir = temporaryFolder

        and: "caching is enabled"
        // https://docs.gradle.org/current/userguide/build_cache.html#sec:build_cache_enable
        new File(projectDir, "gradle.properties") << "org.gradle.caching=true"

        when: "running the plugin"
        def runner = createRunner(projectDir)

        then: "the execution should run the plugin"
        def result = runner.build()
        assertPluginExecuted(result)

        and: "output exists"
        def expectedGenerated = projectDir.toPath().resolve("build/git.properties").toFile()
        Assertions.assertTrue(expectedGenerated.exists(), "Does not exists $expectedGenerated")
        def originalLines = expectedGenerated.readLines()

        and: "we delete the file by accident"
        expectedGenerated.delete()
        Assertions.assertFalse(expectedGenerated.exists(), "Should not exists $expectedGenerated")

        when: "the plugin get's executed again"
        result = runner.build()
        assertTaskOutcome(result, TaskOutcome.FROM_CACHE)
        Assertions.assertTrue(expectedGenerated.exists(), "Was not regenerated $expectedGenerated")

        and:
        def newlyGeneratedLines = expectedGenerated.readLines()
        Assertions.assertEquals(originalLines, newlyGeneratedLines)
    }

    @Test
    void propertiesAreExposedToProject() {
        given: "a dummy project"
        def projectDir = temporaryFolder
        def marker = "==============MARKER=============="

        // and: "caching is enabled"
        // https://docs.gradle.org/current/userguide/build_cache.html#sec:build_cache_enable
        // new File(projectDir, "gradle.properties") << "org.gradle.caching=true"

        and: "we have a dummy task that consumes the generated properties"
        new File(projectDir, "build.gradle").withWriterAppend("UTF-8") {
            it.write(
                    """
                    task printPropTask(type: DefaultTask) {
                        outputs.upToDateWhen { false }
                        // dependsOn (tasks.gitCommitIdGenerationTask)
                        doLast {
                            // println("${marker}1: \${project?.ext?.gitProperties}${marker}")
                            // println("${marker}2: \${project?.ext?.gitProperties.get('git.commit.id.full')}${marker}")
                            // println("${marker}3: \${project?.ext?.gitProperties.get('git.commit.id.abbrev', 'EMPTY')}${marker}")
                            // println("${marker}4: \${project?.ext?.gitProperties()}${marker}")
                            // println("${marker}5: \${project?.ext?.gitProperties('git.commit.id.full')}${marker}")
                            // println("${marker}6: \${project?.ext?.gitProperties('git.commit.id.abbrev')}${marker}")
                            // println("${marker}7: \${project?.ext?.gitProperties['git.commit.id.full']}${marker}")
                            println("${marker}\${project?.ext?.gitProperties['git.commit.id.abbrev']}${marker}")
                        }
                    }
                    """.stripIndent()
            )
        }

        when: "running the plugin"
        def runner = createRunner(projectDir, [":printPropTask"])

        then: "the execution should run the plugin"
        def result = runner.build()
        assertPluginExecuted(result)

        and: "the output contains the abbrivated commit from the repository"
        def expectedAbbrevCommit = getAbbrevCommit(projectDir)
        def markerLine = result.output.readLines().find {it.contains(marker)}
        Assertions.assertTrue(markerLine.contains("${marker}${expectedAbbrevCommit}${marker}"), markerLine)

        and: "running it again should not run the plugin again"
        result = runner.build()
        assertPluginSkipped(result)

        and: "the output contains the abbrivated commit from the repository"
        markerLine = result.output.readLines().find {it.contains(marker)}
        Assertions.assertTrue(markerLine.contains("${marker}${expectedAbbrevCommit}${marker}"), markerLine)
    }
}

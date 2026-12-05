package io.github.git.commit.id.gradle.plugin

import org.gradle.testkit.runner.GradleRunner
import org.gradle.util.GradleVersion
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.Tag
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

import java.util.stream.Stream

/**
 * Verifies that the plugin works with older (and newer) versions of gradle.
 *
 * Those tests download a gradle distribution for every tested version and are therefore not part
 * of the regular {@code test} task. Run them with {@code ./gradlew gradleCompatibilityTest}.
 *
 * Gradle versions before 9.0 are executed on Java 11 (the bytecode level of the plugin and a Java
 * version that is supported by all of them), the gradle task passes the location of the Java 11
 * installation via the {@link #JAVA_11_HOME_PROPERTY} system property.
 */
@Tag(GradleCompabilityTest.TAG)
class GradleCompabilityTest extends AbstractGradleTest {
    static final String TAG = "gradle-compatibility"
    static final String JAVA_11_HOME_PROPERTY = "gitCommitId.gradleCompatibilityTest.java11Home"

    @ParameterizedTest(name = "Gradle {0} {1}")
    @MethodSource("getGradleTestParams")
    void testPluginSupported(String gradleVersion, List<String> extraExecutionArgs) {
        given: "a dummy project"
        def projectDir = temporaryFolder

        and: "gradle versions before 9.0 are executed with Java 11"
        if (GradleVersion.version(gradleVersion) < GradleVersion.version("9.0")) {
            def java11Home = System.getProperty(JAVA_11_HOME_PROPERTY)
            Assumptions.assumeTrue(java11Home != null,
                    "Gradle ${gradleVersion} requires the system property ${JAVA_11_HOME_PROPERTY}")
            def javaHome = new File(java11Home).absolutePath.replace('\\', '/')
            new File(projectDir, "gradle.properties") << "org.gradle.java.home=${javaHome}\n"
        }

        when: "running the plugin"
        def runner = GradleRunner.create()
                .withGradleVersion(gradleVersion)
                .withPluginClasspath()
                .withArguments(
                        ":${GitCommitIdPluginGenerationTask.NAME}".toString(),
                        "--stacktrace", "--debug",
                        *extraExecutionArgs)
                .withProjectDir(projectDir)

        then: "the execution should run the plugin"
        def result = runner.build()
        assertPluginExecuted(result)

        and: "running it again should not run the plugin again"
        result = runner.build()
        assertPluginSkipped(result)
    }

    private static Stream<Arguments> getGradleTestParams() {
        def noArgs = Collections.<String>emptyList()
        def configurationCache = ["--configuration-cache"]
        return Stream.of(
                // 5.0 - 5.2 are not supported:
                // Extension injection is only supported for 5.3 and onwards https://github.com/gradle/gradle/issues/24947
                Arguments.of("5.3.1", noArgs),
                // the last version without the ValueSource API
                Arguments.of("6.0", noArgs),
                Arguments.of("6.1", noArgs),
                Arguments.of("6.9.4", noArgs),
                Arguments.of("7.6.6", noArgs),
                Arguments.of("8.14.4", noArgs),
                Arguments.of("8.14.4", configurationCache),
                Arguments.of("9.9.3", noArgs),
                Arguments.of("9.9.3", configurationCache),
        )
    }
}

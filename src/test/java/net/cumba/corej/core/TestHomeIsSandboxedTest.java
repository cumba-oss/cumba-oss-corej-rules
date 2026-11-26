package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * The negative control behind {@code HomeStaysCleanExtension} (PLAN-define-ct-evaluation review
 * round 1, H1): this module's test JVM resolves {@code user.home} to {@code target/test-home}, so
 * every app-default fallback ({@code ~/.cumbaDataBrowser/…}) lands under {@code target/}, never in
 * the developer's real home. Red on a pom that lost the Surefire {@code <user.home>} property, and
 * — because the pitest {@code jvmArgs} carry the same {@code -Duser.home} — red under
 * {@code -P Pitest} too if that one is lost.
 */
class TestHomeIsSandboxedTest
{

    @SuppressFBWarnings(value = "ENV_USE_PROPERTY_INSTEAD_OF_ENV",
            justification = "user.home is the property under test (the pom redirects it), so the real home can only come from the environment")
    @Test
    void userHomeIsRedirectedToTargetTestHome()
    {
        // A Maven run only (review round 3, M2): the redirect is a pom control, and an IDE run
        // (the owner's) cannot set it - a permanent red there would only teach people to ignore
        // this class. projectBasedir is passed by every Surefire block and pitest jvmArgs.
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("projectBasedir") != null,
                "not a Maven run");
        Path home = Path.of(System.getProperty("user.home")).toAbsolutePath();
        assertEquals("test-home", home.getFileName().toString(),
                "user.home must be <module>/target/test-home in a test JVM, but is " + home);
        assertTrue(
                home.getParent() != null
                        && "target".equals(home.getParent().getFileName().toString()),
                "user.home must sit directly under target/, but is " + home);
        // The real home is the environment's; the redirect never touches it. (The engine has no
        // home tier of its own, so no HomeStaysCleanExtension here - review round 2.)
        String env = System.getenv("HOME") != null ? System.getenv("HOME")
                : System.getenv("USERPROFILE");
        assertTrue(env == null || !home.equals(Path.of(env).toAbsolutePath()),
                "user.home must not be the real home " + env);
    }
}

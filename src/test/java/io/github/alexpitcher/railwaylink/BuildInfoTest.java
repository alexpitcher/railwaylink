package io.github.alexpitcher.railwaylink;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Properties;
import org.junit.jupiter.api.Test;

class BuildInfoTest {
    private static Properties props(String... kv) { var p = new Properties(); for (int i = 0; i < kv.length; i += 2) p.setProperty(kv[i], kv[i + 1]); return p; }

    @Test void readsTheFieldsTheBuildWrites() {
        var b = BuildInfo.parse(props("commit", "0123456789abcdef0123456789abcdef01234567", "dirty", "false", "run", "42", "version", "0.1.0-alpha1"));
        assertEquals("0123456789ab", b.shortCommit());
        assertFalse(b.dirty());
        assertTrue(b.describe().contains("0123456789abcdef0123456789abcdef01234567"), "the full commit is in the line, so it can be pasted into git show");
        assertTrue(b.describe().contains("0.1.0-alpha1") && b.describe().contains("run 42"));
    }

    @Test void aDirtyBuildSaysSo() {
        assertTrue(BuildInfo.parse(props("commit", "abc", "dirty", "true")).describe().contains("uncommitted"));
    }

    @Test void missingOrBlankFieldsNeverThrowAndNeverPassForACommit() {
        var b = BuildInfo.parse(props("commit", "  "));
        assertEquals("unknown", b.commit());
        assertEquals("unknown", BuildInfo.unknown().shortCommit());
        assertEquals("abc", BuildInfo.parse(props("commit", "abc")).shortCommit());
    }
}

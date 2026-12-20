package io.github.alexpitcher.railwaylink;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BuildInfoTest {
    @Test void theBuildRecordsAVersionAndACommitNotAPlaceholder() {
        assertFalse(BuildInfo.commit().contains("${"), "the property file must be expanded at build time");
        assertTrue(BuildInfo.describe().contains("commit "));
        assertFalse(BuildInfo.commit().isBlank());
    }
}

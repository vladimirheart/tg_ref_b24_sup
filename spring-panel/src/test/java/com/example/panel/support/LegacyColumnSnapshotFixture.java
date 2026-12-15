package com.example.panel.support;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

/** Preserve every old value and row while allowing later migrations to add columns. */
public final class LegacyColumnSnapshotFixture {
    private LegacyColumnSnapshotFixture() {}
    public static void assertPreserved(List<Map<String,Object>> before,List<Map<String,Object>> after) {
        assertThat(after).hasSize(before.size());
        for(int i=0;i<before.size();i++)assertThat(after.get(i)).containsAllEntriesOf(before.get(i));
    }
}

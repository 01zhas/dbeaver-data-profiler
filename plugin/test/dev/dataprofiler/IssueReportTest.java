package dev.dataprofiler;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import dev.dataprofiler.core.IssueReport;

class IssueReportTest {
	@Test
	void reportHasOnlyPluginVersionsAndPlatform() {
		assertEquals("Plugin: Data Profiler 1.0\nDBeaver: 26.2\nPlatform: Linux amd64\n\nWhat happened:\n",
				IssueReport.text("Data Profiler", "1.0", "26.2", "Linux amd64"));
	}
}

package org.alexmond.yaml.validator.output;

import com.networknt.schema.output.OutputUnit;
import org.alexmond.yaml.validator.YamlSchemaValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class ErrorSummaryTest {

	private static final String TESTDATA = "src/test/resources/testdata/";

	private static final String FEATURES = TESTDATA + "geo-features.json";

	private static final String VALID = TESTDATA + "valid.json";

	@Autowired
	private YamlSchemaValidator validator;

	private Map<String, OutputUnit> results() {
		Map<String, OutputUnit> files = new LinkedHashMap<>();
		files.putAll(this.validator.validate(FEATURES, TESTDATA + "geo-schema.json"));
		files.putAll(this.validator.validate(VALID, TESTDATA + "sample-schema.json"));
		return files;
	}

	@ParameterizedTest
	@CsvSource({ "/features/12/properties/evidence, /features/*/properties/evidence", "/features/0, /features/*",
			"/a/1/b/22/c, /a/*/b/*/c", "/a1/b2, /a1/b2", "'', ''", "/CityObjects/b-17, /CityObjects/b-17" })
	void testWildcard(String pointer, String expected) {
		assertEquals(expected, ErrorSummary.wildcard(pointer));
	}

	@Test
	void testSummarizeGroupsAndOrders() {
		List<ErrorSummary.FileSummary> summaries = new ErrorSummary(results(), 2).summarize();

		assertEquals(2, summaries.size());
		ErrorSummary.FileSummary features = summaries.get(0);
		assertFalse(features.valid());
		assertEquals(4, features.errors());
		assertEquals(2, features.groups().size());

		ErrorSummary.Group pattern = features.groups().get(0);
		assertEquals(3, pattern.getCount());
		assertEquals("/features/*/properties/evidence", pattern.getPath());
		assertEquals(2, pattern.getExamples().size(), "examples are capped at the requested number");
		assertEquals("/features/0/properties/evidence (feature apollo-temple)", pattern.getExamples().get(0).display());
		assertEquals(1, features.groups().get(1).getCount());

		assertTrue(summaries.get(1).valid());
		assertTrue(summaries.get(1).groups().isEmpty());
	}

	@Test
	void testSummaryGroupKeyIncludesMessage() {
		OutputUnit result = new OutputUnit();
		result.setValid(false);
		result.setDetails(List.of(detail("/features/0", "required property 'geometry' not found"),
				detail("/features/1", "required property 'name' not found"),
				detail("/features/2", "required property 'geometry' not found")));

		List<ErrorSummary.Group> groups = new ErrorSummary(Map.of("f.json", result), 3).summarize().get(0).groups();

		assertEquals(2, groups.size(), "same rule and path but different messages are separate groups");
		assertEquals(2, groups.get(0).getCount());
		assertEquals("/features/*", groups.get(0).getPath());
		assertEquals(1, groups.get(1).getCount());
	}

	private static OutputUnit detail(String pointer, String message) {
		OutputUnit detail = new OutputUnit();
		detail.setValid(false);
		detail.setInstanceLocation(pointer);
		detail.setSchemaLocation("schema.json#/properties/features/items");
		detail.setErrors(Map.of("required", message));
		return detail;
	}

	@Test
	void testSummaryWithoutExamples() {
		ErrorSummary.FileSummary features = new ErrorSummary(results(), -1).summarize().get(0);
		assertTrue(features.groups().stream().allMatch((g) -> g.getExamples().isEmpty()));
	}

	@Test
	void testSummaryOfFileLevelError() {
		OutputUnit broken = new OutputUnit();
		broken.setValid(false);
		broken.setErrors(Map.of("error", "No schema found"));
		ErrorSummary summary = new ErrorSummary(Map.of("broken.yaml", broken), 3);

		String text = summary.toText(false);
		assertTrue(text.contains("broken.yaml: invalid (1 error in 1 group)"), text);
		assertTrue(text.contains(" error  1 error\n   No schema found"), text);
		assertTrue(summary.toCompact().contains("broken.yaml: [error] x1: No schema found"), summary.toCompact());
	}

	@Test
	void testToText() {
		String text = new ErrorSummary(results(), 3).toText(false);

		assertTrue(text.startsWith("Validation Result: invalid\n"), text);
		assertTrue(text.contains(FEATURES + ": invalid (4 errors in 2 groups)"), text);
		assertTrue(text.contains(" pattern  #/$defs/evidence_text  /features/*/properties/evidence  3 errors  (e.g. "
				+ "/features/0/properties/evidence (feature apollo-temple), "
				+ "/features/2/properties/evidence (feature stoa), /features/3/properties/evidence)"), text);
		assertTrue(text.contains("   does not match the regex pattern ^[a-z]+$"), text);
		assertTrue(text.contains(VALID + ": ok\n"), text);
		assertTrue(text.endsWith("1/2 files valid, 4 errors\n"), text);
	}

	@Test
	void testToJson() {
		JsonNode root = JsonMapper.builder().build().readTree(new ErrorSummary(results(), 1).toJson());

		assertEquals(2, root.path("summary").path("files").asInt());
		assertEquals(1, root.path("summary").path("invalid").asInt());
		assertEquals(4, root.path("summary").path("errors").asInt());
		assertEquals(2, root.path("summary").path("groups").asInt());
		JsonNode group = root.path("results").path(0).path("groups").path(0);
		assertEquals("pattern", group.path("keyword").asString());
		assertEquals("/features/*/properties/evidence", group.path("path").asString());
		assertEquals(3, group.path("count").asInt());
		assertEquals("does not match the regex pattern ^[a-z]+$", group.path("message").asString());
		assertEquals(1, group.path("examples").size());
		assertEquals("feature apollo-temple", group.path("examples").path(0).path("object").asString());
		assertTrue(root.path("results").path(1).path("valid").asBoolean());
		assertTrue(root.path("results").path(1).path("groups").isMissingNode());
	}

	@Test
	void testToCompact() {
		String compact = new ErrorSummary(results(), 1).toCompact();

		assertTrue(compact.startsWith("# 1/2 files valid, 4 errors\n"), compact);
		assertTrue(compact.contains(FEATURES + ": [pattern] /features/*/properties/evidence x3 "
				+ "(e.g. /features/0/properties/evidence (feature apollo-temple)): "
				+ "does not match the regex pattern ^[a-z]+$\n"), compact);
		assertTrue(compact.contains(FEATURES + ": [required] /features/* x1 (e.g. /features/1 (feature 7)): "),
				compact);
	}

}

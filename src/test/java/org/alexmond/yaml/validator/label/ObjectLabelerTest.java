package org.alexmond.yaml.validator.label;

import com.networknt.schema.output.OutputUnit;
import org.alexmond.yaml.validator.YamlSchemaValidator;
import org.alexmond.yaml.validator.config.ObjectLabelRule;
import org.alexmond.yaml.validator.config.ObjectLabelSettings;
import org.alexmond.yaml.validator.config.YamlSchemaValidatorConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class ObjectLabelerTest {

	private static final String TESTDATA = "src/test/resources/testdata/";

	private static final String SCHEMA = TESTDATA + "geo-schema.json";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final ObjectLabeler DEFAULTS = ObjectLabeler.of(ObjectLabelSettings.defaultRules());

	@Autowired
	private YamlSchemaValidator validator;

	@Autowired
	private YamlSchemaValidatorConfig config;

	@AfterEach
	void restoreConfig() {
		this.config.setObjectLabels(new ObjectLabelSettings());
	}

	private static JsonNode read(String file) {
		File source = new File(TESTDATA + file);
		return file.endsWith(".yaml") ? YAMLMapper.builder().build().readTree(source) : MAPPER.readTree(source);
	}

	private static ObjectLabelRule rule(String name, String whenPointer, String whenValues, String under,
			String label) {
		ObjectLabelRule.When when = null;
		if (whenPointer != null) {
			List<String> values = (whenValues != null) ? new ArrayList<>(List.of(whenValues.split(";")))
					: new ArrayList<>();
			when = new ObjectLabelRule.When(whenPointer, values);
		}
		return new ObjectLabelRule(name, when, under, label);
	}

	@ParameterizedTest
	@CsvSource(nullValues = "NULL",
			value = { "geo-features.json, /features/0/properties/evidence, feature apollo-temple",
					"geo-features.json, /features/1, feature 7",
					"geo-features.json, /features/2/properties/evidence, feature stoa",
					"geo-features.json, /features/3/properties/evidence, NULL", "geo-features.json, /features/99, NULL",
					"geo-features.json, /features/x/properties, NULL", "geo-features.json, /features, NULL",
					"geo-features.json, /type, NULL", "geo-features.json, '', NULL",
					"geo-cityjson.json, /CityObjects/b-17/attributes/height, Building b-17",
					"geo-cityjson.json, /CityObjects/wall~12/attributes/height, OtherConstruction wall/2",
					"geo-cityjson.json, /CityObjects/untyped/attributes/height, NULL",
					"geo-cityjson.json, /CityObjects/missing, NULL",
					"geo-not-geo.json, /features/0/properties/evidence, NULL" })
	void testDefaultRules(String file, String pointer, String expected) {
		assertEquals(expected, DEFAULTS.labelFor(read(file), pointer));
	}

	@ParameterizedTest
	@CsvSource(nullValues = "NULL", value = {
			// when + nested field
			"/kind, List, /items/*, {metadata/name}, /items/0/spec/replicas, web",
			// literal text, $key as an array index
			"/kind, List, /items/*, item #{$key} ({metadata/name}), /items/1/spec, item #1 (db)",
			// no 'when': applies to every document; $key as an object key
			"NULL, NULL, /services/*, service {$key}, /services/api/image, service api",
			// 'when' without values: the pointer only has to exist
			"/services, NULL, /services/*, {$key}, /services/api, api",
			// condition not met
			"/kind, Deployment, /items/*, {metadata/name}, /items/0/spec/replicas, NULL",
			// condition pointer missing from the document
			"/type, FeatureCollection, /items/*, {metadata/name}, /items/0, NULL",
			// pointer outside the pattern
			"/kind, List, /items/*, {metadata/name}, /kind, NULL",
			// placeholder resolves to nothing, so no label
			"/kind, List, /items/*, {metadata/uid}, /items/0, NULL",
			// a container is not a label value
			"/kind, List, /items/*, {metadata}, /items/0, NULL",
			// first alternative missing, second found
			"/kind, List, /items/*, {metadata/uid|metadata/name}, /items/0, web",
			// literal (non-wildcard) segment in the middle of the pattern
			"NULL, NULL, /items/*/spec, {replicas}, /items/1/spec/replicas, 2" })
	void testCustomRules(String whenPointer, String whenValues, String under, String label, String pointer,
			String expected) {
		ObjectLabeler labeler = ObjectLabeler.of(List.of(rule("custom", whenPointer, whenValues, under, label)));
		assertEquals(expected, labeler.labelFor(read("labels-custom.yaml"), pointer));
	}

	@Test
	void testFirstMatchingRuleWins() {
		ObjectLabeler labeler = ObjectLabeler.of(List.of(rule("a", null, null, "/items/*", "{metadata/uid}"),
				rule("b", null, null, "/items/*", "{metadata/name}"),
				rule("c", null, null, "/items/*", "never {$key}")));
		assertEquals("web", labeler.labelFor(read("labels-custom.yaml"), "/items/0"));
	}

	@ParameterizedTest
	@CsvSource(nullValues = "NULL",
			value = { "NULL, {id}, object label rule 'bad': 'under' must be a JSON Pointer such as /features/*",
					"items/*, {id}, object label rule 'bad': 'under' must be a JSON Pointer",
					"/, {id}, object label rule 'bad': 'under' must be a JSON Pointer",
					"/items/*, NULL, object label rule 'bad': 'label' is required",
					"/items/*, ' ', object label rule 'bad': 'label' is required" })
	void testInvalidRules(String under, String label, String expected) {
		List<ObjectLabelRule> rules = List.of(rule("bad", null, null, under, label));
		String error = ObjectLabeler.check(rules);
		assertNotNull(error);
		assertTrue(error.startsWith(expected), error);
		assertThrows(IllegalArgumentException.class, () -> ObjectLabeler.of(rules));
	}

	@Test
	void testInvalidWhenPointer() {
		String error = ObjectLabeler.check(List.of(rule(null, "type", null, "/items/*", "{id}")));
		assertNotNull(error);
		assertTrue(error.startsWith("object label rule '#0': 'when.pointer' must be a JSON Pointer"), error);
		assertNull(ObjectLabeler.check(ObjectLabelSettings.defaultRules()));
		assertNull(ObjectLabeler.check(null));
	}

	@Test
	void testApplyKeepsExistingAnnotations() {
		OutputUnit detail = new OutputUnit();
		detail.setInstanceLocation("/features/0/properties/evidence");
		detail.setAnnotations(Map.of("title", "Evidence"));
		OutputUnit result = new OutputUnit();
		result.setDetails(List.of(detail));

		DEFAULTS.apply(read("geo-features.json"), result);

		assertEquals("feature apollo-temple", ObjectLabeler.labelOf(detail));
		assertEquals("Evidence", detail.getAnnotations().get("title"));
	}

	@Test
	void testApplyIgnoresEmptyInput() {
		JsonNode root = read("geo-features.json");
		DEFAULTS.apply(root, null);
		DEFAULTS.apply(null, new OutputUnit());
		OutputUnit noDetails = new OutputUnit();
		DEFAULTS.apply(root, noDetails);
		assertNull(noDetails.getDetails());
		assertNull(DEFAULTS.labelFor(null, "/features/0"));
		assertNull(ObjectLabeler.labelOf(null));
		assertNull(ObjectLabeler.labelOf(new OutputUnit()));
	}

	@ParameterizedTest
	@CsvSource({ "geo-features.json, true", "geo-features.json, false", "geo-cityjson.json, true",
			"geo-not-geo.json, true" })
	void testValidateLabelsErrors(String file, boolean enabled) {
		this.config.getObjectLabels().setEnabled(enabled);
		String path = TESTDATA + file;

		OutputUnit result = this.validator.validate(path, SCHEMA).get(path);

		assertFalse(result.isValid());
		Map<String, String> labels = new LinkedHashMap<>();
		result.getDetails().forEach((d) -> labels.put(d.getInstanceLocation(), ObjectLabeler.labelOf(d)));
		boolean expectLabels = enabled && !file.equals("geo-not-geo.json");
		assertEquals(expectLabels, labels.values().stream().anyMatch((l) -> l != null), labels.toString());
		if (expectLabels && file.equals("geo-features.json")) {
			assertEquals("feature apollo-temple", labels.get("/features/0/properties/evidence"));
			assertEquals("feature 7", labels.get("/features/1"));
			assertNull(labels.get("/features/3/properties/evidence"));
		}
		if (expectLabels && file.equals("geo-cityjson.json")) {
			assertEquals("OtherConstruction wall/2", labels.get("/CityObjects/wall~12/attributes/height"));
		}
	}

	@Test
	void testValidateUsesReplacedRules() {
		this.config.getObjectLabels()
			.setRules(List.of(rule("not-geo", null, null, "/features/*", "row {properties/evidence}")));
		String path = TESTDATA + "geo-not-geo.json";

		OutputUnit result = this.validator.validate(path, SCHEMA).get(path);

		assertEquals("row BAD", ObjectLabeler.labelOf(result.getDetails().get(0)));
	}

	@Test
	void testEmptyRuleAndEmptyWhenValuesAreRejected() {
		assertEquals("object label rule #0 is empty", ObjectLabeler.check(Arrays.asList((ObjectLabelRule) null)));
		ObjectLabelRule rule = rule("nulls", "/type", null, "/items/*", "{id}");
		rule.getWhen().setValues(Arrays.asList("List", null));
		assertEquals("object label rule 'nulls': 'when.values' must not contain empty values",
				ObjectLabeler.check(List.of(rule)));
		String error = ObjectLabeler.check(List.of(new ObjectLabelRule("nopointer",
				new ObjectLabelRule.When(null, new ArrayList<>()), "/items/*", "{id}")));
		assertNotNull(error);
		assertTrue(error.startsWith("object label rule 'nopointer': 'when.pointer' must be a JSON Pointer"), error);
	}

	@Test
	void testBrokenRulesNeverPassAsValid() {
		// The runner rejects bad rules up front; if they reach the validator anyway, the
		// file must still be reported as invalid, not dropped from the results.
		this.config.getObjectLabels().setRules(Arrays.asList((ObjectLabelRule) null));
		String path = TESTDATA + "geo-features.json";

		OutputUnit result = this.validator.validate(path, SCHEMA).get(path);

		assertFalse(result.isValid());
		assertEquals("object label rule #0 is empty", result.getErrors().get("error"));
	}

}

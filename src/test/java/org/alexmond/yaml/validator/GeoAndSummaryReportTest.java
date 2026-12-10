package org.alexmond.yaml.validator;

import org.alexmond.yaml.validator.config.ReportType;
import org.alexmond.yaml.validator.config.YamlSchemaValidatorConfig;
import org.alexmond.yaml.validator.output.FilesOutput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end report checks for GeoJSON/CityJSON object labels and summary mode, run
 * through the real runner and validator.
 */
@SpringBootTest
@ActiveProfiles("test")
class GeoAndSummaryReportTest {

	private static final String TESTDATA = "src/test/resources/testdata/";

	private static final String FEATURES = TESTDATA + "geo-features.json";

	private final ByteArrayOutputStream outContent = new ByteArrayOutputStream();

	private final PrintStream originalOut = System.out;

	@Autowired
	private YamlSchemaValidator validator;

	@Autowired
	private Environment environment;

	@BeforeEach
	void setUp() {
		System.setOut(new PrintStream(this.outContent, true, StandardCharsets.UTF_8));
	}

	@AfterEach
	void tearDown() {
		System.setOut(this.originalOut);
	}

	private String run(YamlSchemaValidatorConfig config, String... args) {
		config.setSchema(TESTDATA + "geo-schema.json");
		YamlSchemaValidatorRunner runner = new YamlSchemaValidatorRunner(config, this.validator, this.environment);
		FilesOutput result = runner.validate(new DefaultApplicationArguments(args));
		assertFalse(result.isValid());
		return this.outContent.toString(StandardCharsets.UTF_8);
	}

	private static YamlSchemaValidatorConfig config(ReportType reportType) {
		YamlSchemaValidatorConfig config = new YamlSchemaValidatorConfig();
		config.setReportType(reportType);
		config.setColor(false);
		return config;
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "TEXT | Path: /features/0/properties/evidence (feature apollo-temple)",
			"JSON | \"objectLabel\" : \"feature apollo-temple\"", "YAML | objectLabel: \"feature apollo-temple\"",
			"SARIF | At path '/features/0/properties/evidence' (feature apollo-temple): does not match",
			"JUNIT | feature apollo-temple /features/0/properties/evidence: does not match",
			"LLM | \"object\" : \"feature apollo-temple\"" })
	void testEveryReportCarriesObjectLabel(ReportType reportType, String expected) {
		String out = run(config(reportType), FEATURES);
		assertTrue(out.contains(expected), out);
		assertTrue(out.contains("/features/0/properties/evidence"), "pointer path is kept: " + out);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = {
					"--summary | TEXT | false | (e.g. /features/0/properties/evidence (feature apollo-temple), "
							+ "/features/2/properties/evidence (feature stoa), /features/3/properties/evidence)",
					"--summary=1 | TEXT | false | (e.g. /features/0/properties/evidence (feature apollo-temple))",
					"--summary | JSON | false | \"path\" : \"/features/*/properties/evidence\"",
					"--summary | LLM | false | \"groups\" : 2",
					"--summary=0 | LLM | true | " + FEATURES + ": [pattern] /features/*/properties/evidence x3: ",
					"--no-summary | TEXT | false |  Path: /features/0/properties/evidence (feature apollo-temple)" })
	void testSummaryOption(String option, ReportType reportType, boolean compact, String expected) {
		YamlSchemaValidatorConfig config = config(reportType);
		config.setCompact(compact);
		// Mirrors Spring binding: a bare --summary binds the empty string.
		if (option.startsWith("--summary")) {
			config.setSummary(option.startsWith("--summary=") ? option.substring("--summary=".length()) : "");
		}
		String out = run(config, option, FEATURES);
		assertTrue(out.contains(expected), out);
	}

	@ParameterizedTest
	@CsvSource({ "YAML, 'instanceLocation: \"/features/3/properties/evidence\"'",
			"SARIF, At path '/features/3/properties/evidence'", "JUNIT, does not match the regex pattern" })
	void testSummaryIgnoredByFullReports(ReportType reportType, String expected) {
		YamlSchemaValidatorConfig config = config(reportType);
		config.setSummary("");
		String out = run(config, "--summary", FEATURES);
		assertTrue(out.contains(expected), out);
		assertFalse(out.contains("/features/*"), out);
	}

	@ParameterizedTest
	@CsvSource({ "abc", "-1", "1000" })
	void testSummaryRejectsBadValue(String value) {
		YamlSchemaValidatorConfig config = config(ReportType.TEXT);
		config.setSchema(TESTDATA + "geo-schema.json");
		config.setSummary(value);
		YamlSchemaValidatorRunner runner = new YamlSchemaValidatorRunner(config, this.validator, this.environment);

		assertNull(runner.validate(new DefaultApplicationArguments(FEATURES)));
		String out = this.outContent.toString(StandardCharsets.UTF_8);
		assertTrue(out.contains("--summary must be a whole number of examples (0-999), got: " + value), out);
	}

}

package org.alexmond.yaml.validator;

import com.networknt.schema.output.OutputUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.alexmond.yaml.validator.config.YamlSchemaValidatorConfig;
import org.alexmond.yaml.validator.label.ObjectLabeler;
import org.alexmond.yaml.validator.output.ErrorSummary;
import org.alexmond.yaml.validator.output.FilesOutput;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.info.BuildProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Spring Boot Application Runner that handles YAML/JSON schema validation. This runner
 * processes command line arguments, validates input files against JSON schemas, and
 * outputs validation results in various formats (JSON, YAML, JUnit, or colored text).
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class YamlSchemaValidatorRunner implements ApplicationRunner {

	private static final int DEFAULT_SUMMARY_EXAMPLES = 3;

	private static final Pattern SUMMARY_VALUE = Pattern.compile("\\d{1,3}");

	private final YamlSchemaValidatorConfig config;

	private final YamlSchemaValidator yamlSchemaValidator;

	private final Environment environment;

	/**
	 * Build metadata (from the {@code build-info} Maven goal); optional so the runner
	 * still works when constructed without a Spring context (e.g. in tests).
	 */
	@Autowired(required = false)
	private BuildProperties buildProperties;

	/**
	 * Executes the validation process when the application starts. Handles command line
	 * arguments, validates configuration, processes input files, and outputs results in
	 * the specified format.
	 * @param args Application arguments containing validation options and file paths
	 */
	@Override
	public void run(ApplicationArguments args) {
		if (environment.matchesProfiles("test")) {
			return;
		}
		FilesOutput filesOutput = validate(args);

		if (filesOutput == null || filesOutput.isValid()) {
			System.exit(0);
		}
		else {
			System.exit(1);
		}

	}

	public FilesOutput validate(ApplicationArguments args) {
		log.warn(args.toString());
		if (args.containsOption("help")) {
			printHelp();
			return null;
		}
		String configError = validateConfig(args);
		if (configError != null) {
			System.out.println("Configuration error:" + configError);
			printHelp();
			return null;
		}
		Map<String, OutputUnit> allResultsl = new LinkedHashMap<>();
		List<String> files = args.getNonOptionArgs();
		if (config.getFiles() != null && !config.getFiles().isEmpty()) {
			files = config.getFiles();
		}

		if (files.isEmpty() || files.contains("-")) {
			try {
				// If "-" is present in the middle of file list, we should probably only
				// read from stdin once.
				// For simplicity, if no files or "-" is present, we read from stdin.
				var result = yamlSchemaValidator.validate(System.in, "stdin", config.getSchema());
				allResultsl.putAll(result);
			}
			catch (RuntimeException ex) {
				log.error("Unexpected error during validation of stdin", ex);
			}
			// Remove "-" from files to avoid trying to open it as a file later
			files.removeIf((f) -> f.equals("-"));
		}

		files.forEach((file) -> {
			try {
				var result = yamlSchemaValidator.validate(file, config.getSchema());
				allResultsl.putAll(result);
			}
			catch (RuntimeException ex) {
				log.error("Unexpected error during validation", ex);
			}
		});
		FilesOutput filesOutput = new FilesOutput(allResultsl);

		Integer summaryExamples = summaryExamples();
		String reportContent = (summaryExamples != null) ? summaryReport(filesOutput, summaryExamples)
				: fullReport(filesOutput);

		if (config.getReportFileName() != null) {
			try {
				Files.writeString(Path.of(config.getReportFileName()), reportContent);
			}
			catch (Exception ex) {
				log.error("Failed to write report to file: {}", config.getReportFileName(), ex);
			}
		}
		else {
			System.out.println(reportContent);
		}
		return filesOutput;
	}

	private String fullReport(FilesOutput filesOutput) {
		return switch (config.getReportType()) {
			case JSON -> filesOutput.toJsonString();
			case YAML -> filesOutput.toYamlString();
			case JUNIT -> filesOutput.toJunitString();
			case SARIF -> filesOutput.toSarifString(appVersion());
			case LLM -> filesOutput.toLlmString(config.isCompact());
			default -> filesOutput.toColoredString(config.isColor());
		};
	}

	/**
	 * Renders the grouped summary for the report types that support it; YAML, JUnit and
	 * SARIF always carry every error, so they ignore summary mode.
	 */
	private String summaryReport(FilesOutput filesOutput, int examples) {
		ErrorSummary summary = new ErrorSummary(filesOutput.getFiles(), examples);
		return switch (config.getReportType()) {
			case JSON -> summary.toJson();
			case LLM -> config.isCompact() ? summary.toCompact() : summary.toJson();
			case TEXT -> summary.toText(config.isColor());
			default -> fullReport(filesOutput);
		};
	}

	/**
	 * Resolves the number of examples per group in summary mode. An empty value (a bare
	 * {@code --summary}) means the default; the value was checked by
	 * {@link #validateConfig}.
	 * @return examples per group, or null when summary mode is off
	 */
	private Integer summaryExamples() {
		String value = config.getSummary();
		if (value == null) {
			return null;
		}
		return value.isBlank() ? DEFAULT_SUMMARY_EXAMPLES : Integer.parseInt(value.trim());
	}

	/**
	 * Displays usage instructions and available command line options. Exits the
	 * application with status code 0 after printing the help message.
	 */
	/**
	 * Resolves the tool version from the {@code build-info} metadata, falling back to
	 * "unknown" when it is unavailable (e.g. no Spring context).
	 * @return the application version
	 */
	private String appVersion() {
		return (this.buildProperties != null) ? this.buildProperties.getVersion() : "unknown";
	}

	private void printHelp() {
		String helpText = """
				Usage: java -jar yaml-schema-validator.jar [options] [<file1> <file2> ...]

				Note: If no files are provided, or if '-' is used as a filename, the tool reads from stdin.

				Options:
				  --help                               Show this help message
				  --schema=<path>                      Path to the JSON schema file (required unless schema-override is false)
				  --schema-override=<true|false>       If set, uses --schema instead of $schema from YAML/JSON
				  --report-type=<type>                 Output format: text (default), json, yaml, junit, sarif, llm
				  --report-file-name=<name>            Write report to the given file (prints to stdout if not set)
				  --http-timeout=<dur>                 HTTP timeout for fetching remote schemas (e.g., 10s, 2m). Default: 10s
				  --ignore-ssl-errors=<true|false>     Ignore SSL certificate validation errors when fetching schemas
				  --color=<true|false>                 Use ANSI colors in text output (default: enabled)
				  --compact=<true|false>               LLM report as one diagnostic line per error (default: false)
				  --summary[=<n>]                      Group errors by rule and path, show counts and the first n
				                                       examples per group (default n: 3; text, json and llm reports)
				  --object-labels.enabled=<true|false> Name the object each error belongs to, e.g. the GeoJSON feature
				                                       or CityJSON city object (default: enabled; rules are configurable)
				""";
		System.out.println(helpText);
	}

	/**
	 * Validates the application configuration based on provided arguments.
	 * @param args Application arguments to validate
	 * @return Error message if validation fails, null if validation succeeds
	 */
	private String validateConfig(ApplicationArguments args) {
		if (config.isSchemaOverride() && config.getSchema() == null) {
			return "Schema path must be provided when schemaPathOverride is enabled";
		}
		if (config.getObjectLabels() != null) {
			String ruleError = ObjectLabeler.check(config.getObjectLabels().getRules());
			if (ruleError != null) {
				return ruleError;
			}
		}
		String summary = config.getSummary();
		if (summary != null && !summary.isBlank() && !SUMMARY_VALUE.matcher(summary.trim()).matches()) {
			return "--summary must be a whole number of examples (0-999), got: " + summary;
		}
		return null;
	}

}

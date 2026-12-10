package org.alexmond.yaml.validator.output;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonRootName;
import com.networknt.schema.output.OutputUnit;
import lombok.Data;
import org.alexmond.yaml.validator.label.ObjectLabeler;

import org.springframework.boot.ansi.AnsiColor;
import org.springframework.boot.ansi.AnsiOutput;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.util.Map;

/**
 * Represents the output format for file validation results. This class handles the
 * structured output of validation results for multiple files, providing various output
 * formats including colored console output, JSON, YAML, and JUnit XML.
 *
 * @see <a href=
 * "https://json-schema.org/draft/2020-12/json-schema-core#name-output-formatting">Output
 * Formatting</a>
 */
@Data
@JsonInclude(Include.NON_NULL)
@JsonRootName("")
@JsonPropertyOrder({ "valid", "files" })
@JsonIgnoreProperties(ignoreUnknown = true)
public class FilesOutput {

	/**
	 * Indicates whether all files in the validation set are valid.
	 */
	private boolean valid;

	/**
	 * Maps filenames to their corresponding validation results.
	 */
	private Map<String, OutputUnit> files;

	/**
	 * Constructs a new FilesOutput instance with the given validation results.
	 * @param files Map of filename to validation results
	 */
	public FilesOutput(Map<String, OutputUnit> files) {
		this.files = files;
		this.valid = files.values().stream().allMatch(OutputUnit::isValid);
	}

	// Existing toColoredString, toJsonString, toYamlString methods unchanged...

	/**
	 * Converts the validation results to a human-readable string with optional ANSI color
	 * formatting.
	 * @param color true to enable ANSI color output, false for plain text
	 * @return formatted string representation of the validation results
	 */

	public String toColoredString(boolean color) {
		AnsiOutput.Enabled previous = AnsiOutput.getEnabled();
		AnsiOutput.setEnabled(color ? AnsiOutput.Enabled.ALWAYS : AnsiOutput.Enabled.NEVER);
		try {
			StringBuilder result = new StringBuilder();
			result.append("Validation Result: ");
			if (valid) {
				result.append(AnsiOutput.toString(AnsiColor.GREEN, "ok", AnsiColor.DEFAULT));
			}
			else {
				result.append(AnsiOutput.toString(AnsiColor.RED, "invalid", AnsiColor.DEFAULT));
			}
			result.append('\n');

			files.forEach((filename, output) -> {
				result.append(filename).append(": ");
				if (output.isValid()) {
					result.append(AnsiOutput.toString(AnsiColor.GREEN, "ok", AnsiColor.DEFAULT));
				}
				else {
					result.append(AnsiOutput.toString(AnsiColor.RED, "invalid", AnsiColor.DEFAULT));
				}
				result.append('\n');

				if (!output.isValid() && output.getErrors() != null) {
					output.getErrors()
						.forEach((label, message) -> result.append(" " + label + ": ").append(message).append('\n'));
				}

				if (!output.isValid() && output.getDetails() != null) {
					output.getDetails().forEach((detail) -> {
						String object = ObjectLabeler.labelOf(detail);
						result.append(" Details:\n Path: ")
							.append(detail.getInstanceLocation())
							.append((object != null) ? " (" + object + ")" : "")
							.append("\n Schema: ")
							.append(detail.getSchemaLocation())
							.append('\n');
						if (detail.getErrors() != null) {
							detail.getErrors()
								.forEach((label, message) -> result.append(' ')
									.append(label)
									.append(": ")
									.append(message)
									.append('\n'));
						}
					});
				}
			});

			return result.toString();
		}
		finally {
			AnsiOutput.setEnabled(previous);
		}
	}

	/**
	 * Converts the validation results to a JSON string representation.
	 * @return JSON string of the validation results
	 * @throws RuntimeException if JSON conversion fails
	 */
	public String toJsonString() {
		JsonMapper jsonMapper = JsonMapper.builder().build();
		try {
			return jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(this);
		}
		catch (Exception ex) {
			throw new RuntimeException("Error converting to JSON", ex);
		}
	}

	/**
	 * Converts the validation results to a YAML string representation.
	 * @return YAML string of the validation results
	 * @throws RuntimeException if YAML conversion fails
	 */
	public String toYamlString() {
		YAMLMapper yamlMapper = YAMLMapper.builder().build();
		try {
			return yamlMapper.writerWithDefaultPrettyPrinter().writeValueAsString(this);
		}
		catch (Exception ex) {
			throw new RuntimeException("Error converting to YAML", ex);
		}
	}

	/**
	 * Converts the validation results to JUnit XML format.
	 * @return JUnit XML string representation of the validation results
	 */
	public String toJunitString() {
		FilesOutputToJunit junitOutput = new FilesOutputToJunit(files);
		return junitOutput.toJunitString();
	}

	/**
	 * Converts the validation results to SARIF JSON format.
	 * @return SARIF JSON string representation of the validation results
	 */
	public String toSarifString() {
		FilesOutputToSarif sarifOutput = new FilesOutputToSarif(files);
		return sarifOutput.toSarifString();
	}

	/**
	 * Converts the validation results to SARIF JSON format, tagging the tool driver with
	 * the given version.
	 * @param version the tool version to record in the SARIF driver (from build-info)
	 * @return SARIF JSON string representation of the validation results
	 */
	public String toSarifString(String version) {
		FilesOutputToSarif sarifOutput = new FilesOutputToSarif(files, version);
		return sarifOutput.toSarifString();
	}

	/**
	 * Converts the validation results to an LLM-friendly report.
	 * @param compact true for compiler-style diagnostic lines, false for structured JSON
	 * @return LLM-oriented string representation of the validation results
	 */
	public String toLlmString(boolean compact) {
		FilesOutputToLlm llmOutput = new FilesOutputToLlm(files);
		return llmOutput.toLlmString(compact);
	}

}

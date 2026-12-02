package org.alexmond.yaml.validator.output;

import com.networknt.schema.output.OutputUnit;
import org.alexmond.yaml.validator.label.ObjectLabeler;
import org.springframework.boot.ansi.AnsiColor;
import org.springframework.boot.ansi.AnsiOutput;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Summary view of validation results for files that break one rule in many places. Errors
 * are grouped per file by schema keyword, schema location, message and instance path with
 * array indexes replaced by {@code *}. Each group carries its count and the first few
 * example pointers; groups are ordered by count, largest first.
 */
public class ErrorSummary {

	private static final Pattern INDEX_SEGMENT = Pattern.compile("/\\d+(?=/|$)");

	private final Map<String, OutputUnit> files;

	private final int maxExamples;

	/**
	 * Creates a summary over the given results.
	 * @param files map of file name to validation result
	 * @param maxExamples number of example pointers to keep per group
	 */
	public ErrorSummary(Map<String, OutputUnit> files, int maxExamples) {
		this.files = files;
		this.maxExamples = Math.max(0, maxExamples);
	}

	/**
	 * Replaces every all-digit pointer segment with {@code *}.
	 * @param pointer a JSON Pointer
	 * @return the pointer with array indexes wildcarded
	 */
	static String wildcard(String pointer) {
		return INDEX_SEGMENT.matcher(pointer).replaceAll("/*");
	}

	/**
	 * Builds the per-file summaries in input order.
	 * @return one summary per file
	 */
	List<FileSummary> summarize() {
		List<FileSummary> result = new ArrayList<>();
		this.files.forEach((file, unit) -> result.add(summarize(file, unit)));
		return result;
	}

	private FileSummary summarize(String file, OutputUnit unit) {
		Map<String, Group> groups = new LinkedHashMap<>();
		int total = 0;
		if (!unit.isValid()) {
			if (unit.getErrors() != null) {
				for (Map.Entry<String, Object> error : unit.getErrors().entrySet()) {
					add(groups, error.getKey(), null, "", String.valueOf(error.getValue()), null);
					total++;
				}
			}
			if (unit.getDetails() != null) {
				for (OutputUnit detail : unit.getDetails()) {
					if (detail.getErrors() == null) {
						continue;
					}
					String pointer = (detail.getInstanceLocation() != null) ? detail.getInstanceLocation() : "";
					String object = ObjectLabeler.labelOf(detail);
					for (Map.Entry<String, Object> error : detail.getErrors().entrySet()) {
						add(groups, error.getKey(), detail.getSchemaLocation(), pointer,
								String.valueOf(error.getValue()), object);
						total++;
					}
				}
			}
		}
		List<Group> sorted = new ArrayList<>(groups.values());
		sorted.sort(Comparator.comparingInt(Group::getCount).reversed());
		return new FileSummary(file, unit.isValid(), total, sorted);
	}

	private void add(Map<String, Group> groups, String keyword, String schemaLocation, String pointer, String message,
			String object) {
		String path = wildcard(pointer);
		String key = String.join("\u0000", keyword, String.valueOf(schemaLocation), path, message);
		Group group = groups.computeIfAbsent(key, (k) -> new Group(keyword, schemaLocation, path, message));
		group.count++;
		if (group.examples.size() < this.maxExamples) {
			group.examples.add(new Example(pointer, object));
		}
	}

	/**
	 * Renders the summary as human-readable text.
	 * @param color true to enable ANSI colors
	 * @return the text summary
	 */
	public String toText(boolean color) {
		AnsiOutput.Enabled previous = AnsiOutput.getEnabled();
		AnsiOutput.setEnabled(color ? AnsiOutput.Enabled.ALWAYS : AnsiOutput.Enabled.NEVER);
		try {
			List<FileSummary> summaries = summarize();
			boolean allValid = summaries.stream().allMatch(FileSummary::valid);
			StringBuilder out = new StringBuilder("Validation Result: ").append(verdict(allValid)).append('\n');
			for (FileSummary summary : summaries) {
				out.append(summary.file()).append(": ").append(verdict(summary.valid()));
				if (!summary.valid()) {
					out.append(" (").append(errorCount(summary.errors())).append(" in ");
					out.append(plural(summary.groups().size(), "group")).append(')');
				}
				out.append('\n');
				summary.groups().forEach((group) -> appendGroup(out, group));
			}
			out.append(totals(summaries)).append('\n');
			return out.toString();
		}
		finally {
			AnsiOutput.setEnabled(previous);
		}
	}

	private void appendGroup(StringBuilder out, Group group) {
		out.append(' ').append(group.keyword);
		if (group.schemaLocation != null) {
			out.append("  ").append(shortSchemaLocation(group.schemaLocation));
		}
		if (!group.path.isEmpty()) {
			out.append("  ").append(group.path);
		}
		out.append("  ").append(errorCount(group.count));
		if (!group.examples.isEmpty() && !group.path.isEmpty()) {
			List<String> examples = group.examples.stream().map(Example::display).toList();
			out.append("  (e.g. ").append(String.join(", ", examples)).append(')');
		}
		out.append("\n   ").append(group.message).append('\n');
	}

	/**
	 * Renders the summary as structured JSON: a leading {@code summary} with totals, then
	 * per-file {@code results} with their groups.
	 * @return the JSON summary
	 */
	public String toJson() {
		List<FileSummary> summaries = summarize();
		Map<String, Object> totals = new LinkedHashMap<>();
		long valid = summaries.stream().filter(FileSummary::valid).count();
		totals.put("files", summaries.size());
		totals.put("valid", valid);
		totals.put("invalid", summaries.size() - valid);
		totals.put("errors", summaries.stream().mapToInt(FileSummary::errors).sum());
		totals.put("groups", summaries.stream().mapToInt((s) -> s.groups().size()).sum());

		List<Map<String, Object>> results = new ArrayList<>();
		for (FileSummary summary : summaries) {
			Map<String, Object> fileResult = new LinkedHashMap<>();
			fileResult.put("file", summary.file());
			fileResult.put("valid", summary.valid());
			if (!summary.valid()) {
				fileResult.put("errors", summary.errors());
				fileResult.put("groups", summary.groups().stream().map(Group::toMap).toList());
			}
			results.add(fileResult);
		}

		Map<String, Object> root = new LinkedHashMap<>();
		root.put("summary", totals);
		root.put("results", results);
		try {
			return JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(root);
		}
		catch (Exception ex) {
			throw new IllegalStateException("Error converting summary to JSON", ex);
		}
	}

	/**
	 * Renders the summary as compiler-style lines, one per group.
	 * @return the compact summary
	 */
	public String toCompact() {
		List<FileSummary> summaries = summarize();
		StringBuilder out = new StringBuilder("# ").append(totals(summaries)).append('\n');
		for (FileSummary summary : summaries) {
			for (Group group : summary.groups()) {
				out.append(summary.file()).append(": [").append(group.keyword).append(']');
				if (!group.path.isEmpty()) {
					out.append(' ').append(group.path);
				}
				out.append(" x").append(group.count);
				if (!group.examples.isEmpty() && !group.path.isEmpty()) {
					List<String> examples = group.examples.stream().map(Example::display).toList();
					out.append(" (e.g. ").append(String.join(", ", examples)).append(')');
				}
				out.append(": ").append(group.message).append('\n');
			}
		}
		return out.toString();
	}

	private static String totals(List<FileSummary> summaries) {
		long valid = summaries.stream().filter(FileSummary::valid).count();
		int errors = summaries.stream().mapToInt(FileSummary::errors).sum();
		return valid + "/" + summaries.size() + " files valid, " + errorCount(errors);
	}

	private static String verdict(boolean valid) {
		return valid ? AnsiOutput.toString(AnsiColor.GREEN, "ok", AnsiColor.DEFAULT)
				: AnsiOutput.toString(AnsiColor.RED, "invalid", AnsiColor.DEFAULT);
	}

	private static String errorCount(int count) {
		return plural(count, "error");
	}

	private static String plural(int count, String noun) {
		return count + " " + noun + ((count == 1) ? "" : "s");
	}

	/**
	 * Keeps the fragment of a schema location ({@code #/...}) for display, since the
	 * document part is the same long path or URL on every line.
	 */
	private static String shortSchemaLocation(String schemaLocation) {
		int hash = schemaLocation.indexOf('#');
		return (hash >= 0) ? schemaLocation.substring(hash) : schemaLocation;
	}

	/**
	 * Summary of one file.
	 *
	 * @param file file name
	 * @param valid whether the file is valid
	 * @param errors total number of errors
	 * @param groups error groups, largest first
	 */
	record FileSummary(String file, boolean valid, int errors, List<Group> groups) {
	}

	/**
	 * One example of a group: the exact pointer and, when known, the object label.
	 *
	 * @param pointer JSON Pointer of the failing instance
	 * @param object GeoJSON/CityJSON object label, or null
	 */
	record Example(String pointer, String object) {

		String display() {
			return (this.object != null) ? this.pointer + " (" + this.object + ")" : this.pointer;
		}

		Map<String, Object> toMap() {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("pointer", this.pointer);
			if (this.object != null) {
				map.put("object", this.object);
			}
			return map;
		}

	}

	/**
	 * A group of errors that share keyword, schema location, message and wildcarded path.
	 */
	static final class Group {

		private final String keyword;

		private final String schemaLocation;

		private final String path;

		private final String message;

		private final List<Example> examples = new ArrayList<>();

		private int count;

		Group(String keyword, String schemaLocation, String path, String message) {
			this.keyword = keyword;
			this.schemaLocation = schemaLocation;
			this.path = path;
			this.message = message;
		}

		int getCount() {
			return this.count;
		}

		String getPath() {
			return this.path;
		}

		List<Example> getExamples() {
			return this.examples;
		}

		Map<String, Object> toMap() {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("keyword", this.keyword);
			if (this.schemaLocation != null) {
				map.put("schemaLocation", this.schemaLocation);
			}
			map.put("path", this.path);
			map.put("count", this.count);
			map.put("message", this.message);
			map.put("examples", this.examples.stream().map(Example::toMap).toList());
			return map;
		}

	}

}

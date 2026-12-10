package org.alexmond.yaml.validator.label;

import com.networknt.schema.output.OutputUnit;
import org.alexmond.yaml.validator.config.ObjectLabelRule;
import tools.jackson.core.JsonPointer;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names the object an error belongs to, using configurable {@link ObjectLabelRule rules},
 * so that an error deep inside a large document can be traced back to its source row. The
 * label is stored as an annotation on the error's {@link OutputUnit} (key
 * {@value #ANNOTATION}); the JSON Pointer in {@code instanceLocation} is never changed.
 * The labeler knows no file formats: GeoJSON and CityJSON support are just its default
 * rules.
 */
public final class ObjectLabeler {

	/**
	 * Annotation key that holds the object label on an error's output unit.
	 */
	public static final String ANNOTATION = "objectLabel";

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]*)}");

	private static final String KEY = "$key";

	private final List<CompiledRule> rules;

	private ObjectLabeler(List<CompiledRule> rules) {
		this.rules = rules;
	}

	/**
	 * Compiles the given rules.
	 * @param rules label rules, tried in order
	 * @return a labeler for the rules
	 * @throws IllegalArgumentException if a rule is invalid
	 */
	public static ObjectLabeler of(List<ObjectLabelRule> rules) {
		List<CompiledRule> compiled = new ArrayList<>();
		if (rules != null) {
			for (int i = 0; i < rules.size(); i++) {
				compiled.add(compile(rules.get(i), i));
			}
		}
		return new ObjectLabeler(compiled);
	}

	/**
	 * Checks the given rules.
	 * @param rules label rules
	 * @return a description of the first invalid rule, or null when all are valid
	 */
	public static String check(List<ObjectLabelRule> rules) {
		try {
			of(rules);
			return null;
		}
		catch (IllegalArgumentException ex) {
			return ex.getMessage();
		}
	}

	/**
	 * Returns the object label stored on an error detail.
	 * @param detail an error detail
	 * @return the label, or null when the error has none
	 */
	public static String labelOf(OutputUnit detail) {
		if (detail == null || detail.getAnnotations() == null) {
			return null;
		}
		Object label = detail.getAnnotations().get(ANNOTATION);
		return (label != null) ? label.toString() : null;
	}

	/**
	 * Adds object labels to every error detail of a validation result.
	 * @param root the validated document
	 * @param result the validation result to annotate in place
	 */
	public void apply(JsonNode root, OutputUnit result) {
		if (result == null || result.getDetails() == null || root == null) {
			return;
		}
		List<CompiledRule> active = this.rules.stream().filter((rule) -> rule.appliesTo(root)).toList();
		if (active.isEmpty()) {
			return;
		}
		for (OutputUnit detail : result.getDetails()) {
			String label = labelFor(active, root, detail.getInstanceLocation());
			if (label != null) {
				Map<String, Object> annotations = new LinkedHashMap<>();
				if (detail.getAnnotations() != null) {
					annotations.putAll(detail.getAnnotations());
				}
				annotations.put(ANNOTATION, label);
				detail.setAnnotations(annotations);
			}
		}
	}

	/**
	 * Resolves the label of the object that contains the given instance location.
	 * @param root the validated document
	 * @param pointer JSON Pointer of the failing instance
	 * @return the label from the first matching rule, or null
	 */
	public String labelFor(JsonNode root, String pointer) {
		if (root == null) {
			return null;
		}
		return labelFor(this.rules.stream().filter((rule) -> rule.appliesTo(root)).toList(), root, pointer);
	}

	private static String labelFor(List<CompiledRule> active, JsonNode root, String pointer) {
		if (pointer == null || pointer.isEmpty()) {
			return null;
		}
		String[] segments = pointer.substring(1).split("/", -1);
		for (CompiledRule rule : active) {
			String label = rule.label(root, segments);
			if (label != null) {
				return label;
			}
		}
		return null;
	}

	private static CompiledRule compile(ObjectLabelRule rule, int index) {
		if (rule == null) {
			throw new IllegalArgumentException("object label rule #" + index + " is empty");
		}
		String name = (rule.getName() != null) ? rule.getName() : "#" + index;
		String prefix = "object label rule '" + name + "': ";
		if (rule.getUnder() == null || !rule.getUnder().startsWith("/") || rule.getUnder().length() < 2) {
			throw new IllegalArgumentException(
					prefix + "'under' must be a JSON Pointer such as /features/*, got: " + rule.getUnder());
		}
		if (rule.getLabel() == null || rule.getLabel().isBlank()) {
			throw new IllegalArgumentException(prefix + "'label' is required");
		}
		JsonPointer whenPointer = null;
		List<String> whenValues = List.of();
		if (rule.getWhen() != null) {
			String pointer = rule.getWhen().getPointer();
			String pointerError = prefix + "'when.pointer' must be a JSON Pointer such as /type, got: " + pointer;
			// Jackson reads a null pointer as the document root, so reject it explicitly.
			if (pointer == null || !pointer.startsWith("/")) {
				throw new IllegalArgumentException(pointerError);
			}
			try {
				whenPointer = JsonPointer.compile(pointer);
			}
			catch (IllegalArgumentException ex) {
				throw new IllegalArgumentException(pointerError, ex);
			}
			if (rule.getWhen().getValues() != null) {
				if (rule.getWhen().getValues().contains(null)) {
					throw new IllegalArgumentException(prefix + "'when.values' must not contain empty values");
				}
				whenValues = List.copyOf(rule.getWhen().getValues());
			}
		}
		String[] under = rule.getUnder().substring(1).split("/", -1);
		return new CompiledRule(whenPointer, whenValues, under, rule.getLabel());
	}

	/**
	 * Reads a scalar node as text; null for missing, null, object or array nodes.
	 */
	private static String scalar(JsonNode node) {
		if (node == null || node.isMissingNode() || node.isNull() || node.isContainer()) {
			return null;
		}
		return node.asString();
	}

	private record CompiledRule(JsonPointer whenPointer, List<String> whenValues, String[] under, String template) {

		boolean appliesTo(JsonNode root) {
			if (this.whenPointer == null) {
				return true;
			}
			JsonNode value = root.at(this.whenPointer);
			if (this.whenValues.isEmpty()) {
				return !value.isMissingNode();
			}
			String text = scalar(value);
			return text != null && this.whenValues.contains(text);
		}

		String label(JsonNode root, String[] segments) {
			if (segments.length < this.under.length) {
				return null;
			}
			StringBuilder prefix = new StringBuilder();
			for (int i = 0; i < this.under.length; i++) {
				if (!"*".equals(this.under[i]) && !this.under[i].equals(segments[i])) {
					return null;
				}
				prefix.append('/').append(segments[i]);
			}
			JsonPointer objectPointer;
			try {
				objectPointer = JsonPointer.compile(prefix.toString());
			}
			catch (IllegalArgumentException ex) {
				return null;
			}
			JsonNode object = root.at(objectPointer);
			if (object.isMissingNode()) {
				return null;
			}
			return render(object, objectPointer.last().getMatchingProperty());
		}

		private String render(JsonNode object, String key) {
			Matcher matcher = PLACEHOLDER.matcher(this.template);
			StringBuilder out = new StringBuilder();
			while (matcher.find()) {
				String value = resolve(object, key, matcher.group(1));
				if (value == null) {
					return null;
				}
				matcher.appendReplacement(out, Matcher.quoteReplacement(value));
			}
			matcher.appendTail(out);
			return out.toString();
		}

		private static String resolve(JsonNode object, String key, String placeholder) {
			for (String alternative : placeholder.split("\\|")) {
				String path = alternative.trim();
				if (KEY.equals(path)) {
					return key;
				}
				if (path.isEmpty()) {
					continue;
				}
				JsonNode node = object;
				for (String field : path.split("/")) {
					node = node.path(field);
				}
				String value = scalar(node);
				if (value != null) {
					return value;
				}
			}
			return null;
		}

	}

}

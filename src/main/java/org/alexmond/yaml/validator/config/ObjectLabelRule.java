package org.alexmond.yaml.validator.config;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * One object-label rule: in documents that match {@link #getWhen() when}, an error under
 * the {@link #getUnder() under} pattern is labelled with the {@link #getLabel() label}
 * template, resolved against the matched object.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ObjectLabelRule {

	/**
	 * Short name of the rule, used in configuration error messages.
	 */
	private String name;

	/**
	 * Condition on the document. When unset, the rule applies to every document.
	 */
	private When when;

	/**
	 * JSON Pointer pattern of the labelled objects; {@code *} matches any one segment,
	 * for example {@code /features/*}.
	 */
	private String under;

	/**
	 * Label template. {@code {field}} is replaced by a field of the matched object
	 * ({@code a/b} for nested fields, {@code a|b} for the first that exists);
	 * {@code {$key}} is the matched object's key or array index. When a placeholder
	 * resolves to nothing, the error gets no label.
	 */
	private String label;

	/**
	 * Document condition: the value at {@link #getPointer() pointer} must be one of
	 * {@link #getValues() values} (or merely exist, when no values are given).
	 */
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	public static class When {

		/**
		 * JSON Pointer into the document, for example {@code /type}.
		 */
		private String pointer;

		/**
		 * Accepted values at the pointer.
		 */
		private List<String> values = new ArrayList<>();

	}

}

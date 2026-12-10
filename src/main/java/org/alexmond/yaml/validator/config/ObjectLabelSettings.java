package org.alexmond.yaml.validator.config;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings for naming the object an error belongs to (see {@link ObjectLabelRule}). The
 * default rules cover GeoJSON FeatureCollections and CityJSON; setting {@code rules}
 * replaces them, so copy the defaults to keep them alongside your own.
 */
@Data
public class ObjectLabelSettings {

	/**
	 * Flag to add object labels to errors.
	 *
	 * @value true
	 */
	private boolean enabled = true;

	/**
	 * Label rules, tried in order; the first rule that matches an error labels it.
	 * Defaults: GeoJSON features ({@code feature {id|properties/id}} under
	 * {@code /features/*}) and CityJSON city objects ({@code {type} {$key}} under
	 * {@code /CityObjects/*}).
	 */
	private List<ObjectLabelRule> rules = defaultRules();

	/**
	 * The built-in rules for GeoJSON and CityJSON.
	 * @return a new, modifiable list of the default rules
	 */
	public static List<ObjectLabelRule> defaultRules() {
		List<ObjectLabelRule> rules = new ArrayList<>();
		rules.add(new ObjectLabelRule("geojson",
				new ObjectLabelRule.When("/type", new ArrayList<>(List.of("FeatureCollection"))), "/features/*",
				"feature {id|properties/id}"));
		rules.add(new ObjectLabelRule("cityjson",
				new ObjectLabelRule.When("/type", new ArrayList<>(List.of("CityJSON", "CityJSONFeature"))),
				"/CityObjects/*", "{type} {$key}"));
		return rules;
	}

}

package org.alexmond.yaml.validator;

import org.alexmond.yaml.validator.config.ObjectLabelRule;
import org.alexmond.yaml.validator.config.YamlSchemaValidatorConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Pins how command line flags bind: a bare {@code --summary} binds to the empty string
 * (summary on, default examples), and object-label rules given on the command line
 * replace the default rules.
 */
@SpringBootTest(args = { "--summary", "--object-labels.enabled=false", "--object-labels.rules[0].name=k8s",
		"--object-labels.rules[0].when.pointer=/kind", "--object-labels.rules[0].when.values=List",
		"--object-labels.rules[0].under=/items/*", "--object-labels.rules[0].label={metadata/name}" })
@ActiveProfiles("test")
class CliBindingTest {

	@Autowired
	private YamlSchemaValidatorConfig config;

	@Test
	void testBareSummaryBindsToEmptyString() {
		assertEquals("", this.config.getSummary());
	}

	@Test
	void testObjectLabelSettingsBind() {
		assertFalse(this.config.getObjectLabels().isEnabled());
		List<ObjectLabelRule> rules = this.config.getObjectLabels().getRules();
		assertEquals(1, rules.size(), "rules from the command line replace the defaults");
		ObjectLabelRule rule = rules.get(0);
		assertEquals("k8s", rule.getName());
		assertEquals("/kind", rule.getWhen().getPointer());
		assertEquals(List.of("List"), rule.getWhen().getValues());
		assertEquals("/items/*", rule.getUnder());
		assertEquals("{metadata/name}", rule.getLabel());
	}

}

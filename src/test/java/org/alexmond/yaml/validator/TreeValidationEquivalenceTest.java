package org.alexmond.yaml.validator;

import com.networknt.schema.InputFormat;
import com.networknt.schema.OutputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import com.networknt.schema.output.OutputUnit;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The validator passes the parsed tree to NetworkNT instead of serializing it to text and
 * letting NetworkNT parse it again (issue #32). This pins that both paths give the same
 * result, with the number edge cases where NetworkNT's own reader treats decimals
 * specially.
 */
class TreeValidationEquivalenceTest {

	private static final String SCHEMA = """
			{
			  "$schema": "https://json-schema.org/draft/2020-12/schema",
			  "type": "object",
			  "properties": {
			    "cents": { "multipleOf": 0.01 },
			    "tenth": { "multipleOf": 0.1 },
			    "count": { "type": "integer" },
			    "big": { "type": "integer", "maximum": 9223372036854775807 },
			    "exact": { "const": 0.30000000000000004 },
			    "choice": { "enum": [1.1, 2.5, 100] },
			    "ratio": { "type": "number", "exclusiveMaximum": 1 }
			  }
			}
			""";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final YAMLMapper YAML = YAMLMapper.builder().build();

	private static Schema schema() {
		SchemaRegistryConfig config = SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build();
		SchemaRegistry registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
				(builder) -> builder.schemaRegistryConfig(config));
		Schema schema = registry.getSchema(SchemaLocation.of("urn:test:equivalence"), JSON.readTree(SCHEMA));
		schema.initializeValidators();
		return schema;
	}

	private static String render(OutputUnit unit) {
		return JSON.writeValueAsString(unit);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = { "{\"cents\": 0.07}", "{\"cents\": 19.99}", "{\"cents\": 0.071}", "{\"tenth\": 0.3}",
					"{\"tenth\": 1e-1}", "{\"tenth\": 0.30000000000000001}",
					"{\"tenth\": 0.1000000000000000055511151231257827}", "{\"count\": 1.0}", "{\"count\": 1e2}",
					"{\"count\": 1.5}", "{\"count\": 12345678901234567890123}", "{\"big\": 9223372036854775807}",
					"{\"big\": 9223372036854775808}", "{\"exact\": 0.30000000000000004}", "{\"exact\": 0.3}",
					"{\"choice\": 1.1}", "{\"choice\": 1.10}", "{\"choice\": 100.0}", "{\"choice\": 1e2}",
					"{\"ratio\": 0.99999999999999999}", "{\"ratio\": 1}", "{\"ratio\": -0.0}" })
	void testJsonTreeMatchesTextPath(String document) {
		Schema schema = schema();
		JsonNode node = JSON.readTree(document);
		OutputUnit fromTree = schema.validate(node, OutputFormat.LIST);
		OutputUnit fromText = schema.validate(node.toString(), InputFormat.JSON, OutputFormat.LIST);
		assertEquals(render(fromText), render(fromTree), document);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = { "cents: 0.07", "cents: 0.071", "tenth: 0.3", "count: 1.0", "count: 1e2", "count: 0x10",
					"count: 1_000", "big: 9223372036854775808", "exact: 0.30000000000000004", "choice: 1.10",
					"ratio: 0.99999999999999999" })
	void testYamlTreeMatchesTextPath(String document) {
		Schema schema = schema();
		JsonNode node = YAML.readTree(document);
		OutputUnit fromTree = schema.validate(node, OutputFormat.LIST);
		OutputUnit fromText = schema.validate(node.toString(), InputFormat.JSON, OutputFormat.LIST);
		assertEquals(render(fromText), render(fromTree), document);
	}

}

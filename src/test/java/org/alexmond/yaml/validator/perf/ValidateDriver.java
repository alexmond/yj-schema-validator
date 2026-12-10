package org.alexmond.yaml.validator.perf;

import com.networknt.schema.output.OutputUnit;
import com.sun.management.ThreadMXBean;
import org.alexmond.yaml.validator.YamlSchemaValidator;
import org.alexmond.yaml.validator.catalog.SchemaCatalogLoader;
import org.alexmond.yaml.validator.catalog.SchemaDetector;
import org.alexmond.yaml.validator.config.YamlSchemaValidatorConfig;
import org.alexmond.yaml.validator.output.ErrorSummary;
import org.alexmond.yaml.validator.output.FilesOutput;

import java.lang.management.ManagementFactory;
import java.util.Locale;
import java.util.Map;

/**
 * Benchmark driver: one call of {@link #main} validates one file end to end (parse,
 * validate, object labels) and renders the report, without Spring. The validator, and so
 * the compiled schema, is kept across calls, the way a CLI run that validates many files
 * reuses it.
 * <p>
 * Usage: {@code ValidateDriver <file> <schema> [report]} where report is {@code json}
 * (default), {@code text}, {@code summary} or {@code none}. Meant for
 * {@code jvmlens bench --main}; with {@code -Dperf.verbose=true} each call prints its
 * wall time and the exact bytes it allocated, and {@code -Dperf.repeat=n} runs it n times
 * in one JVM.
 */
public final class ValidateDriver {

	private static YamlSchemaValidator validator;

	private static long sink;

	private ValidateDriver() {
	}

	public static void main(String[] args) {
		for (int i = Integer.getInteger("perf.repeat", 1); i > 0; i--) {
			runOnce(args);
		}
	}

	private static void runOnce(String[] args) {
		if (args.length < 2) {
			throw new IllegalArgumentException("usage: ValidateDriver <file> <schema> [json|text|summary|none]");
		}
		String report = (args.length > 2) ? args[2] : "json";
		ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
		long allocBefore = threads.getCurrentThreadAllocatedBytes();
		long start = System.nanoTime();

		Map<String, OutputUnit> results = validator().validate(args[0], args[1]);
		FilesOutput output = new FilesOutput(results);
		String rendered = switch (report) {
			case "text" -> output.toColoredString(false);
			case "summary" -> new ErrorSummary(results, 3).toText(false);
			case "none" -> "";
			default -> output.toJsonString();
		};
		sink += rendered.length() + (output.isValid() ? 1 : 0);

		if (Boolean.getBoolean("perf.verbose")) {
			long millis = (System.nanoTime() - start) / 1_000_000;
			long allocated = threads.getCurrentThreadAllocatedBytes() - allocBefore;
			System.err.printf(Locale.ROOT, "perf: %d ms, %.1f MB allocated, valid=%s, report=%d chars%n", millis,
					allocated / 1048576.0, output.isValid(), rendered.length());
		}
	}

	private static YamlSchemaValidator validator() {
		if (validator == null) {
			YamlSchemaValidatorConfig config = new YamlSchemaValidatorConfig();
			config.setAutoDetect(false);
			config.setSchemaOverride(true);
			validator = new YamlSchemaValidator(config, new SchemaDetector(config, new SchemaCatalogLoader(config)));
		}
		return validator;
	}

	/**
	 * Keeps the rendered output observable so the JIT cannot drop the work.
	 * @return a running checksum of the rendered output sizes
	 */
	public static long sink() {
		return sink;
	}

}

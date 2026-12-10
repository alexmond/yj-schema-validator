package org.alexmond.yaml.validator.perf;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;

/**
 * Writes a synthetic GeoJSON FeatureCollection of a target size for benchmarks. Most
 * bytes are polygon coordinates, as in real generated city models. Output is
 * deterministic for a given seed.
 * <p>
 * Usage: {@code GeoJsonGenerator <out-file> <size-mb> <valid|errors> [seed]}. In
 * {@code errors} mode about one feature in 10 breaks the {@code evidence} pattern, one in
 * 25 has a string {@code height} and one in 50 has no {@code geometry}.
 */
public final class GeoJsonGenerator {

	private static final int POINTS_PER_RING = 24;

	private static final String[] KINDS = { "building", "wall", "road", "tower" };

	private GeoJsonGenerator() {
	}

	public static void main(String[] args) throws IOException {
		if (args.length < 3) {
			throw new IllegalArgumentException("usage: GeoJsonGenerator <out-file> <size-mb> <valid|errors> [seed]");
		}
		Path out = Path.of(args[0]);
		long targetBytes = (long) (Double.parseDouble(args[1]) * 1024 * 1024);
		boolean errors = "errors".equals(args[2]);
		long seed = (args.length > 3) ? Long.parseLong(args[3]) : 42L;
		int features = write(out, targetBytes, errors, seed);
		System.err.printf(Locale.ROOT, "%s: %d features, %d bytes%n", out, features, Files.size(out));
	}

	/**
	 * Writes the collection.
	 * @param out output file
	 * @param targetBytes approximate size to stop at
	 * @param errors whether to plant schema violations
	 * @param seed random seed
	 * @return number of features written
	 * @throws IOException if the file cannot be written
	 */
	public static int write(Path out, long targetBytes, boolean errors, long seed) throws IOException {
		Random random = new Random(seed);
		int count = 0;
		CountingWriter counter = new CountingWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8));
		try (BufferedWriter writer = new BufferedWriter(counter, 1 << 16)) {
			writer.write("{\"type\":\"FeatureCollection\",\"features\":[\n");
			do {
				if (count > 0) {
					writer.write(",\n");
				}
				writeFeature(writer, count, random, errors);
				count++;
				writer.flush();
			}
			while (counter.written < targetBytes);
			writer.write("\n]}\n");
		}
		return count;
	}

	private static void writeFeature(Writer writer, int index, Random random, boolean errors) throws IOException {
		StringBuilder sb = new StringBuilder(1200);
		sb.append("{\"type\":\"Feature\",\"id\":\"f-").append(index).append('"');
		if (!(errors && index % 50 == 7)) {
			sb.append(",\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[");
			double cx = -79.4 + random.nextDouble();
			double cy = 43.6 + random.nextDouble();
			for (int p = 0; p < POINTS_PER_RING; p++) {
				double angle = (p == POINTS_PER_RING - 1) ? 0 : 2 * Math.PI * p / (POINTS_PER_RING - 1);
				double x = cx + 0.0005 * Math.cos(angle);
				double y = cy + 0.0005 * Math.sin(angle);
				if (p > 0) {
					sb.append(',');
				}
				sb.append('[').append(String.format(Locale.ROOT, "%.7f,%.7f,%.2f", x, y, random.nextDouble() * 40));
				sb.append(']');
			}
			sb.append("]]}");
		}
		sb.append(",\"properties\":{\"name\":\"feature ").append(index).append('"');
		sb.append(",\"kind\":\"").append(KINDS[index % KINDS.length]).append('"');
		sb.append(",\"evidence\":\"").append((errors && index % 10 == 3) ? "BAD-" + index : "survey").append('"');
		if (errors && index % 25 == 11) {
			sb.append(",\"height\":\"tall\"");
		}
		else {
			sb.append(",\"height\":").append(String.format(Locale.ROOT, "%.2f", 3 + random.nextDouble() * 60));
		}
		sb.append(",\"year\":").append(1800 + random.nextInt(225));
		sb.append("}}");
		writer.write(sb.toString());
	}

	private static final class CountingWriter extends Writer {

		private final Writer delegate;

		private long written;

		CountingWriter(Writer delegate) {
			this.delegate = delegate;
		}

		@Override
		public void write(char[] buf, int off, int len) throws IOException {
			this.delegate.write(buf, off, len);
			this.written += len;
		}

		@Override
		public void flush() throws IOException {
			this.delegate.flush();
		}

		@Override
		public void close() throws IOException {
			this.delegate.close();
		}

	}

}

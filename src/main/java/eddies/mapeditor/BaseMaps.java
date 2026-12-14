package eddies.mapeditor;

import eddies.mapeditor.GeoData.Country;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The base maps Draw's *A base map…* loads from the net when the map maker chooses them, and
 * keeps: Natural Earth's states and provinces and its named seas, and the world in a year of
 * history (historical-basemaps); see the README beside the built-in countries. Each is one GeoJSON file
 * at a fixed address, read as GeoJSON and nothing else.
 *
 * @param folder where the files are kept for next time
 * @param fetch opens an address of the net
 * @param mostBytes an answer bigger than this is refused
 * @param patience an answer that brings nothing for this long is given up
 */
record BaseMaps(Path folder, Fetch fetch, long mostBytes, Duration patience) {
  /** Natural Earth's states and provinces of today, 1:10m, in the built-in countries' version. */
  static final Source STATES =
      new Source(
          "states and provinces",
          "about 41 MB",
          "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/"
              + "ne_10m_admin_1_states_provinces.geojson",
          "name",
          Optional.of(new Units("admin", "type_en")));

  /** Natural Earth's named seas, gulfs, bays and straits, 1:10m, which name sea zones. */
  static final Source SEAS =
      new Source(
          "named seas",
          "about 1.7 MB",
          "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/"
              + "ne_10m_geography_marine_polys.geojson",
          "name",
          Optional.empty());

  /** The years historical-basemaps has a world of, in order of time. */
  static final List<Year> YEARS =
      Stream.of(
              ("bc123000 bc10000 bc8000 bc5000 bc4000 bc3000 bc2000 bc1500 bc1000 bc700 bc500"
                      + " bc400 bc323 bc300 bc200 bc100 bc1 100 200 300 400 500 600 700 800 900"
                      + " 1000 1100 1200 1279 1300 1400 1492 1500 1530 1600 1650 1700 1715 1783"
                      + " 1800 1815 1871 1872 1873 1878 1879 1880 1900 1914 1920 1930 1938 1945"
                      + " 1960 1994 2000 2010 2012")
                  .split(" "))
          .map(Year::new)
          .toList();

  // the commit is pinned, so a year's file is the one that was looked at
  private static final String YEARS_AT =
      "https://raw.githubusercontent.com/aourednik/historical-basemaps/"
          + "2bc211ee968eef5706857a171e68c199ae47c80f/geojson/world_";
  // to connect, and again for the answer to begin
  private static final Duration CONNECT = Duration.ofSeconds(15);
  // a file's loads take turns, so two dialogs never write it at once
  private static final Map<Path, Object> TURNS = new ConcurrentHashMap<>();

  /** Opens what the address holds; IOException in plain words when it is not there. */
  interface Fetch {
    InputStream open(String url) throws IOException;
  }

  /**
   * A base map of the net.
   *
   * @param title what it is, as a line says while it loads, eg "the world in 1914"
   * @param size how big its file is, about, eg "about 41 MB"
   * @param nameKey the property that names a region
   * @param units what tells regions of one name apart, where each feature is a region of its own,
   *     as a state or province; none where the features of one name are one region, as in a year
   */
  record Source(String title, String size, String url, String nameKey, Optional<Units> units) {
    /** The file's name, on the net and where it is kept. */
    String file() {
      return url.substring(url.lastIndexOf('/') + 1);
    }

    // all that is kept of a region's properties
    private Set<String> keys() {
      return Stream.concat(
              Stream.of(nameKey), units.stream().flatMap(u -> Stream.of(u.countryKey, u.kindKey)))
          .collect(Collectors.toSet());
    }
  }

  /** The properties that name a region's country and its kind, eg County or City. */
  record Units(String countryKey, String kindKey) {}

  /** A year as its file names it, eg bc323 or 1914; written "323 BC" or "1914". */
  record Year(String id) {
    Source source() {
      final String url = YEARS_AT + id + ".geojson";
      return new Source("the world in " + this, "1 to 4 MB", url, "NAME", Optional.empty());
    }

    @Override
    public String toString() {
      return id.startsWith("bc") ? id.substring(2) + " BC" : id;
    }
  }

  /**
   * The editor's own: kept in the user's eddies-map-editor/Base maps, beside Backups, so the
   * tests' folder goes with theirs; loaded over HTTP, at most 100 MB, given up after 30 s
   * without a byte, eg when the computer sleeps or changes its network while it loads.
   */
  static BaseMaps ofEditor() {
    return new BaseMaps(
        MapFolder.backupsFolder().resolveSibling("Base maps"),
        BaseMaps::overHttp,
        100_000_000,
        Duration.ofSeconds(30));
  }

  /** Whether the base map is kept here, so it is read and not loaded from the net. */
  boolean isKept(final Source source) {
    return Files.isRegularFile(folder.resolve(source.file()));
  }

  /**
   * The base map's regions by name: read from its file kept here, else loaded from the net and
   * kept first. A kept file that does not read is deleted and loaded again, once. IOException in
   * plain words when the net does not answer, breaks off, answers too much or with what does not
   * read; then nothing is kept.
   */
  List<Country> load(final Source source) throws IOException {
    final Path file = folder.resolve(source.file());
    synchronized (TURNS.computeIfAbsent(file.toAbsolutePath(), path -> new Object())) {
      try {
        if (Files.isRegularFile(file)) {
          try {
            return read(file, source);
          } catch (final IOException e) {
            // broken, eg cut short by a full disk: loaded again below
          }
        }
        download(source, file);
        return read(file, source);
      } catch (final OutOfMemoryError e) {
        // what was read is garbage once thrown: the editor goes on
        throw new IOException("it is too big for the memory left", e);
      }
    }
  }

  /** The file's regions; a file that does not read is deleted, so it is never tried again. */
  private static List<Country> read(final Path file, final Source source) throws IOException {
    try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
      final List<GeoData.Feature> features = GeoData.slimFeatures(in, source.keys());
      if (features.isEmpty()) {
        throw new IOException("no regions in it");
      }
      return source
          .units()
          .map(u -> GeoData.regions(features, source.nameKey(), u.countryKey(), u.kindKey()))
          .orElseGet(() -> GeoData.countries(features, source.nameKey()));
    } catch (final IOException e) {
      Files.deleteIfExists(file);
      throw new IOException("the file does not read as GeoJSON", e);
    }
  }

  /** The address's answer written beside the file and moved into its place only when whole. */
  private void download(final Source source, final Path file) throws IOException {
    final Path part = folder.resolve(source.file() + ".part");
    // each read in a thread of its own, so one that never returns is given up
    final ExecutorService reads = Executors.newVirtualThreadPerTaskExecutor();
    try (InputStream in = fetch.open(source.url())) {
      // only once the net answers, so no folder is made for nothing
      Files.createDirectories(folder);
      try (OutputStream out = Files.newOutputStream(part)) {
        final byte[] buffer = new byte[1 << 16];
        long read = 0;
        for (int n = next(in, buffer, reads); n >= 0; n = next(in, buffer, reads)) {
          read += n;
          if (read > mostBytes) {
            throw new IOException("it is bigger than " + mostBytes / 1_000_000 + " MB");
          }
          out.write(buffer, 0, n);
        }
      }
      Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      // not close(), which would wait for a read that never returns
      reads.shutdownNow();
      Files.deleteIfExists(part);
    }
  }

  /** The answer's next bytes, -1 at its end; IOException when none come in time or it breaks. */
  private int next(final InputStream in, final byte[] buffer, final ExecutorService reads)
      throws IOException {
    try {
      return reads.submit(() -> in.read(buffer)).get(patience.toMillis(), TimeUnit.MILLISECONDS);
    } catch (final TimeoutException | ExecutionException e) {
      throw new IOException("the connection broke off", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("the connection broke off", e);
    }
  }

  // the request says nothing of the user or the map: the fixed address and the editor's name
  private static InputStream overHttp(final String url) throws IOException {
    final HttpResponse<InputStream> response;
    try {
      response =
          HttpClient.newBuilder()
              .connectTimeout(CONNECT)
              .followRedirects(HttpClient.Redirect.NORMAL)
              .build()
              .send(
                  HttpRequest.newBuilder(URI.create(url))
                      .timeout(CONNECT)
                      .header("User-Agent", "eddies-map-editor/" + EddiesMapEditor.version())
                      .GET()
                      .build(),
                  HttpResponse.BodyHandlers.ofInputStream());
    } catch (final IOException e) {
      throw new IOException("no connection to the net", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("interrupted", e);
    }
    if (response.statusCode() != 200) {
      response.body().close();
      throw new IOException("the net answered HTTP " + response.statusCode());
    }
    return response.body();
  }
}

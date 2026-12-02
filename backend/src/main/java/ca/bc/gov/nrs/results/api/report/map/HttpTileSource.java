package ca.bc.gov.nrs.results.api.report.map;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Basemap tiles over HTTP from a Leaflet-style template ({@code {z}}, {@code {x}}, {@code {y}}),
 * by default the public DataBC web mercator cache the live map uses
 * ({@code frontend/src/pages/maps/mapConfig.ts DEFAULT_BASEMAP_URL}). Fail-soft: a failed or slow
 * tile is null, and after a failure the source rests for {@link #BACKOFF} so a blocked network
 * (e.g. no egress from the pod) costs one timeout, not one per tile. Tiles are cached (LRU).
 */
public final class HttpTileSource implements OpeningMapPainter.TileSource {

  private static final Logger LOG = LoggerFactory.getLogger(HttpTileSource.class);
  static final Duration BACKOFF = Duration.ofMinutes(5);
  static final int CACHE_TILES = 512;

  private final String template;
  private final Duration timeout;
  private final HttpClient http;
  private final Map<String, BufferedImage> cache = new LinkedHashMap<>(64, 0.75f, true) {
    @Override
    protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> eldest) {
      return size() > CACHE_TILES;
    }
  };
  private volatile long restUntil;

  public HttpTileSource(String template, Duration timeout) {
    this.template = template == null ? "" : template.trim();
    this.timeout = timeout;
    this.http = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NORMAL).build();
  }

  public boolean enabled() {
    return !template.isEmpty();
  }

  @Override
  public BufferedImage tile(int z, int x, int y) {
    if (!enabled() || System.currentTimeMillis() < restUntil) return null;
    String url = template.replace("{z}", Integer.toString(z)).replace("{x}", Integer.toString(x))
        .replace("{y}", Integer.toString(y));
    synchronized (cache) {
      BufferedImage hit = cache.get(url);
      if (hit != null) return hit;
    }
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET()
          .header("User-Agent", "results-api report map").build();
      HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
      if (res.statusCode() != 200) {
        // a missing tile (e.g. 404 beyond the cache's coverage) is not an outage
        if (res.statusCode() >= 500) rest("HTTP " + res.statusCode());
        return null;
      }
      BufferedImage img = ImageIO.read(new ByteArrayInputStream(res.body()));
      if (img != null) {
        synchronized (cache) {
          cache.put(url, img);
        }
      }
      return img;
    } catch (IOException | RuntimeException ex) {
      rest(ex.toString());
      return null;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return null;
    }
  }

  private void rest(String why) {
    restUntil = System.currentTimeMillis() + BACKOFF.toMillis();
    LOG.warn("Basemap tiles unavailable ({}); report maps show the geometry only for {} min", why, BACKOFF.toMinutes());
  }
}

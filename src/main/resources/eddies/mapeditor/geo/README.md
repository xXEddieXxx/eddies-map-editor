# countries.geojson.gz

The country borders Draw's *Borders from geodata…* offers built in (`GeoData.builtIn`).

- **Source**: Natural Earth, Admin 0 – Countries, 1:50m, version 5.1.2:
  `https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_50m_admin_0_countries.geojson`
  (downloaded 2026-12-08).
- **Licence**: public domain (https://www.naturalearthdata.com/about/terms-of-use/).
- **Stripped** to what the editor reads: each feature's `NAME` and its geometry as a
  MultiPolygon, coordinates rounded to 3 decimals (about 100 m), points that then repeat dropped,
  rings left with fewer than 4 points dropped (a polygon whose outer ring is one of them goes
  whole; no polygon of 5.1.2 is), features sorted by name; gzipped. Rounding keeps
  the borders two countries share identical, so they are drawn once.

To make it again, run with Python 3 on the downloaded file:

```python
import json, sys, gzip
data = json.load(open(sys.argv[1], encoding='utf-8'))
def ring(r):
    out = []
    for x, y in r:
        p = [round(x, 3), round(y, 3)]
        if not out or out[-1] != p:
            out.append(p)
    return out
feats = []
for f in data['features']:
    g = f['geometry']
    polys = [g['coordinates']] if g['type'] == 'Polygon' else g['coordinates']
    polys = [[ring(r) for r in p] for p in polys]
    # a polygon whose outer ring is too short goes whole, else a hole would become its outer ring
    polys = [[r for r in p if len(r) >= 4] for p in polys if len(p[0]) >= 4]
    feats.append({"type": "Feature", "properties": {"NAME": f['properties']['NAME']},
                  "geometry": {"type": "MultiPolygon", "coordinates": [p for p in polys if p]}})
feats.sort(key=lambda f: f['properties']['NAME'])
with gzip.open(sys.argv[2], 'wt', encoding='utf-8', compresslevel=9) as out:
    out.write(json.dumps({"type": "FeatureCollection", "features": feats},
                         separators=(',', ':'), ensure_ascii=False))
```

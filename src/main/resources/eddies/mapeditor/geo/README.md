# Base maps

Draw's *A base map…* has three sources of its own: the countries below are shipped with the
editor, the two after them are loaded from the net when a map maker chooses them.

## countries.geojson.gz

The country borders Draw's *A base map…* offers built in (`GeoData.builtIn`).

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

## Loaded when chosen, not shipped

`BaseMaps` loads each as one GeoJSON file from its fixed address, with nothing in the request but
the address and `User-Agent: eddies-map-editor/<version>`, and keeps it in the user's
`eddies-map-editor/Base maps` folder, so it is loaded once. A file is read only as GeoJSON
(`GeoData.slimFeatures`): the name and the polygons, coordinates rounded to 3 decimals as the
built-in countries' are; an answer over 100 MB, one that brings nothing for 30 s or one that does not read is refused
and not kept.

- **States and provinces**: Natural Earth, Admin 1 – States, Provinces, 1:10m, version 5.1.2,
  the version of the built-in countries:
  `https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_10m_admin_1_states_provinces.geojson`
  (about 41 MB, 4,596 features of 253 countries, each a region of its own). Read: `name`, the
  region; `admin`, its country, put in square brackets after a name that regions of more than
  one country have; `type_en`, its kind, put there where one country has the name twice, eg
  "Cork [County]" and "Cork [City]".
  **Licence**: public domain (https://www.naturalearthdata.com/about/terms-of-use/).
- **Named seas**: Natural Earth, Marine Areas (geography_marine_polys), 1:10m, version 5.1.2:
  `https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_10m_geography_marine_polys.geojson`
  (about 1.7 MB, 306 features, 295 named: oceans, seas, gulfs, bays, straits). Read: `name`;
  features without one are left out. Loaded when a base map is drawn with its names, never
  shown as a choice: Draw puts each sea's name on the sea, so Done names the sea zone around it
  after it (`DrawEditor.seaPoints`). **Licence**: public domain
  (https://www.naturalearthdata.com/about/terms-of-use/).
- **The world in a year**: the project historical-basemaps,
  https://github.com/aourednik/historical-basemaps, at the commit
  `2bc211ee968eef5706857a171e68c199ae47c80f`:
  `https://raw.githubusercontent.com/aourednik/historical-basemaps/2bc211ee968eef5706857a171e68c199ae47c80f/geojson/world_<year>.geojson`,
  `<year>` one of the 59 in `BaseMaps.YEARS`, eg `bc323` or `1914` (0.7 to 3.7 MB each). Read:
  `NAME`; regions without one are joined as "Unnamed". The borders are approximate
  (`BORDERPRECISION` 1 to 3, not read). **Licence**: GPL-3.0, the editor's own; About names the
  project, and the dialog asks to name it in the notes of a map made from a year.

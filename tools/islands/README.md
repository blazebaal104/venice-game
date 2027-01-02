# Laguna nord

Run from the root of the game. Map geometry and street furniture © OpenStreetMap contributors, ODbL 1.0, https://www.openstreetmap.org/copyright . The local survey used the following map extracts from https://api.openstreetmap.org/api/0.6/map (bbox, west to east longitude and south to north latitude).

| Local name | bbox |
| --- | --- |
| b.osm | 12.402,45.480,12.423,45.493 |
| t.osm | 12.398,45.490,12.430,45.506 |
| m.osm | 12.392,45.479,12.404,45.493 |
| v.osm (Murano reference only) | 12.345,45.451,12.360,45.463 |

Supply the three extracts in a local directory. Review way and relation IDs against that snapshot before regenerating. Dependencies are Python, NumPy, Shapely 2 and mapbox-earcut. Inspect the diff against the newest map before shipping, especially any edits in rows 50 through 63 which these tools replace.

```sh
export PYTHONPATH=tools/procedural
for task in north spans life monuments
do
  python3 tools/islands/$task.py "$survey_dir" || exit 1
done
./gradlew :baker:logicTests :baker:canalBot -Pfull
```

The projection and first 50 tile rows are retained. The coastline, polygons, highway centre lines and bridge footprints are measured. Terrace divisions within block outlines, unmapped storey heights, street dressing and individual architectural details are interpretations. The small craft on trestles are scenery. Town plans feed the existing clock and pedestrian system. The glassworkers are posed figures in the workshop. The three new stop layouts have pedestrian exits but this pass does not edit boat services.

Use the liberta camera pass for matched views. Check near and far wall variants, both night programs, limits, and physical-device frame pacing separately.

#!/bin/bash
# survey -> cards -> models: tools/bridges/run.sh WORK (osm/, wd.csv, dump/, bridges_old.txt in WORK)
set -e; cd "$(dirname "$0")"; W=$1; A=../../app/src/main/assets/bridges
python3 survey.py $W/osm $W/wd.csv $W/dump $W/bridges_old.txt $W/survey.json
python3 place.py $W/survey.json $W/bridges_old.txt $A ${@:2}

#!/bin/bash
# remote.sh NAME "command writing into blend-out/": runs a Blender script on a GitHub machine with this checkout's files
# (committed or not), waits, and puts what it wrote into /tmp/blend-out/NAME. Several can run at once.
set -e; N=$1; CMD=$2; R=$(git rev-parse --show-toplevel); cd "$R"; B=blend/$N; X=$(mktemp)
rm -f $X; export GIT_INDEX_FILE=$X; git read-tree HEAD; git add -A; printf '%s\n' "$CMD" > /tmp/.br_$N; H=$(git hash-object -w /tmp/.br_$N); git update-index --add --cacheinfo 100644,$H,.blend-run
T=$(git write-tree); unset GIT_INDEX_FILE; C=$(git commit-tree $T -p HEAD -m "Blender run $N"); git -c push.negotiate=true push -q -f origin $C:refs/heads/$B
echo "started $C"; for i in $(seq 1 180); do sleep 15; T2=$(git ls-remote origin refs/heads/$B | cut -f1); [ "$T2" != "$C" ] && [ -n "$T2" ] && break; done
[ "$T2" = "$C" ] && { echo "no output after 45 min"; exit 1; }
git fetch -q --depth 1 origin $B; rm -rf /tmp/blend-out/$N; mkdir -p /tmp/blend-out/$N; git archive FETCH_HEAD blend-out | tar -x -C /tmp/blend-out/$N --strip-components=1; tail -15 /tmp/blend-out/$N/log.txt; ls -la /tmp/blend-out/$N | head -40; git push -q origin --delete $B || true

#!/bin/bash
# Tears of Steel, an open film of the Blender Foundation (CC BY), for a demo cinema page.
cd "$(dirname "$0")"; mkdir -p m; cd m
curl -fsSL -m 400 -o t.mov https://download.blender.org/demo/movies/ToS/tears_of_steel_720p.mov || { echo MISSED; ffmpeg -v error -y -f lavfi -i testsrc=s=1280x720:r=12:d=734 -f lavfi -i sine=d=734 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 24 -c:a libmp3lame t.mov; }
ffprobe -v error -show_entries stream=codec_name,width,height:format=duration t.mov
ffmpeg -v error -y -i t.mov -map 0:v:0 -map 0:a:0 -c:v copy -c:a aac -ac 2 -movflags +faststart film.mp4
i=0; for s in 200 40 90 130 270 330 420 500; do ffmpeg -v error -y -ss $s -i t.mov -frames:v 1 -vf "scale=640:360:force_original_aspect_ratio=increase,crop=640:360" $i.jpg; i=$((i+1)); done
cp 0.jpg poster.jpg; ls -l

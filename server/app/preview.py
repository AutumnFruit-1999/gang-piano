"""MusicXML timeline shared by admin preview and rendered recordings."""

import xml.etree.ElementTree as ET

from app.parser import inspect_xml

STEPS = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}


def text(node, tag, default="0"):
    return node.findtext(tag, default).strip()


def build_timeline(xml_text):
    # Keep support checks consistent with publication and import.
    metadata = inspect_xml(xml_text)
    root = ET.fromstring(xml_text)
    parts = [part.findall("measure") for part in root.findall("part")]
    divisions = [1.0] * len(parts)
    beats = [4] * len(parts)
    position = 0.0
    changes = {0.0: 120.0}
    notes, measures = [], []
    ties = {}
    for measure_index in range(max(map(len, parts))):
        end = position
        for part_index, part in enumerate(parts):
            if measure_index >= len(part):
                continue
            cursor = position
            starts = {}
            for node in part[measure_index]:
                if node.tag == "attributes":
                    divisions[part_index] = max(1.0, float(text(node, "divisions", str(divisions[part_index]))))
                    beats[part_index] = int(text(node, "time/beats", str(beats[part_index])))
                elif node.tag == "direction":
                    sound = node.find("sound")
                    if sound is not None and sound.get("tempo"):
                        changes[cursor + float(text(node, "offset")) / divisions[part_index]] = float(
                            sound.get("tempo")
                        )
                elif node.tag in {"backup", "forward"}:
                    cursor += (
                        float(text(node, "duration")) / divisions[part_index] * (-1 if node.tag == "backup" else 1)
                    )
                    end = max(end, cursor)
                elif node.tag == "note":
                    duration = float(text(node, "duration")) / divisions[part_index]
                    voice = text(node, "voice", "1")
                    chord = node.find("chord") is not None
                    start = starts.get(voice, cursor) if chord else cursor
                    if not chord:
                        starts[voice] = cursor
                        cursor += duration
                    end = max(end, cursor, start + duration)
                    pitch = node.find("pitch")
                    if pitch is None or node.find("grace") is not None:
                        continue
                    midi = (
                        (int(text(pitch, "octave")) + 1) * 12 + STEPS[text(pitch, "step")] + int(text(pitch, "alter"))
                    )
                    staff = int(text(node, "staff", "1"))
                    key = (part_index, voice, staff, midi)
                    tie = {mark.get("type") for mark in node.findall("tie")}
                    if "stop" in tie and key in ties:
                        prior = notes[ties[key]]
                        prior["end"] = start + duration
                        if "start" not in tie:
                            del ties[key]
                        continue
                    if "start" in tie:
                        ties[key] = len(notes)
                    notes.append(
                        {
                            "start": start,
                            "end": start + duration,
                            "midi": midi,
                            "hand": "left" if staff >= 2 or part_index > 0 else "right",
                            "fingering": node.findtext("./notations/technical/fingering"),
                            "measure": measure_index + 1,
                        }
                    )
        measures.append({"index": measure_index + 1, "start": position, "end": end, "beats": beats[0]})
        position = end

    def seconds(quarter):
        elapsed, previous, tempo = 0.0, 0.0, 120.0
        for at, bpm in sorted(changes.items()):
            if at > quarter:
                break
            elapsed += (at - previous) * 60 / tempo
            previous, tempo = at, bpm
        return round(elapsed + (quarter - previous) * 60 / tempo, 4)

    return {
        "bpm": metadata["bpm"],
        "durationSec": seconds(position),
        "notes": [
            {
                "startSec": seconds(note["start"]),
                "durSec": round(seconds(note["end"]) - seconds(note["start"]), 4),
                "midi": note["midi"],
                "hand": note["hand"],
                "fingering": note["fingering"],
                "measure": note["measure"],
            }
            for note in sorted(notes, key=lambda note: note["start"])
        ],
        "measures": [
            {
                "index": bar["index"],
                "startSec": seconds(bar["start"]),
                "durSec": round(seconds(bar["end"]) - seconds(bar["start"]), 4),
                "beats": bar["beats"],
            }
            for bar in measures
        ],
    }

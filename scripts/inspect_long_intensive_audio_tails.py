"""Print speech near the end or transfer markers of long Listening recordings."""

import argparse
from pathlib import Path

import av
from faster_whisper import WhisperModel


FOLDER = Path(r"C:\Users\msi gaming\Downloads\AudioLR")
NAMES = [
    "L8 - Calotype photography in Britain and France.mp3",
    "L8 - Employment Survey on Graduates.mp3",
    "L8 - Impact of cars in Australia.mp3",
    "Gamification.mp3",
    "L9 - Absence from work.mp3",
    "L9 - Hospital gardens.mp3",
    "L9 - The archaeological site of Trimera.mp3",
    "L9 - Office Design.mp3",
    "L14_Gastropods Snails and Slugs.mp3",
    "L14_Soundscapes.mp3",
    "L14_Photic Sneezing.mp3",
    "L16_T1_Sea lion tracking study Western Australia.mp3",
]


parser = argparse.ArgumentParser()
parser.add_argument("--markers", action="store_true")
args = parser.parse_args()

original_av_open = av.open


def compatible_av_open(*args, **kwargs):
    kwargs.pop("metadata_errors", None)
    return original_av_open(*args, **kwargs)


av.open = compatible_av_open
model = WhisperModel("tiny.en", device="cpu", compute_type="int8")
for name in NAMES:
    path = FOLDER / name
    assert path.is_file(), path
    segments, info = model.transcribe(
        str(path), language="en", beam_size=1, condition_on_previous_text=False,
        clip_timestamps="0,600" if args.markers else "0",
    )
    segments = list(segments)
    print(f"\n### {name} | duration={round(info.duration)}s | speech_end={round(segments[-1].end)}s", flush=True)
    display = ([segment for segment in segments if
                "end of" in segment.text.lower() or "transfer your answers" in segment.text.lower()]
               if args.markers else segments[-14:])
    for segment in display:
        print(f"{round(segment.start):4d}-{round(segment.end):4d} {segment.text.strip()[:145]}", flush=True)

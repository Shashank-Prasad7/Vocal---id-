# transcribe.py
import os
os.environ["KMP_DUPLICATE_LIB_OK"] = "TRUE"

import sys
import json
from faster_whisper import WhisperModel

def main():
    if len(sys.argv) != 2:
        print(json.dumps({"error": "Usage: transcribe.py <audio_file>"}), file=sys.stderr)
        sys.exit(1)

    audio_path = sys.argv[1]

    try:
        print("Loading model...", file=sys.stderr)
        model = WhisperModel("tiny", device="cpu", compute_type="int8")

        print(f"Transcribing: {audio_path}", file=sys.stderr)
        segments, info = model.transcribe(audio_path, beam_size=5, language=None, word_timestamps=False)

        text = " ".join([seg.text for seg in segments]).strip()
        if not text:
            text = ""

        print(json.dumps({"text": text}))
        sys.exit(0)

    except Exception as e:
        print(json.dumps({"error": str(e)}), file=sys.stderr)
        sys.exit(3)

if __name__ == "__main__":
    main()
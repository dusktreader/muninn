from json import dumps, loads
from uuid import uuid4

from fastapi import FastAPI, Request

app = FastAPI()


@app.post("/v2/upload")
async def upload(request: Request) -> dict[str, str]:
    await request.body()
    return {"upload_url": "http://muninn-fake-provider:8080/uploads/recording"}


@app.post("/v2/transcript")
async def submit_transcript() -> dict[str, str]:
    return {"id": str(uuid4())}


@app.get("/v2/transcript/{transcript_id}")
async def get_transcript(transcript_id: str) -> dict[str, object]:
    return {
        "id": transcript_id,
        "status": "completed",
        "language_code": "en_us",
        "speech_model_used": "e2e-transcription",
        "utterances": [
            {
                "speaker": "A",
                "text": "This is a deterministic deployment end to end transcript.",
                "start": 0,
                "end": 1000,
            }
        ],
    }


@app.post("/v1/chat/completions")
async def complete(request: Request) -> dict[str, object]:
    payload = await request.json()
    user_content = payload["messages"][-1]["content"]
    transcript = loads(user_content)["transcript"]
    evidence_id = transcript["segments"][0]["evidence_id"]
    content = {
        "overview": {
            "text": "The deployment E2E fake service processed the recording.",
            "evidence_span_ids": [evidence_id],
            "confidence": "certain",
            "owner": None,
            "due_date": None,
        },
        "key_topics": [],
        "decisions": [],
        "action_items": [],
    }
    return {"choices": [{"message": {"content": dumps(content)}}]}


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host="0.0.0.0", port=8080)

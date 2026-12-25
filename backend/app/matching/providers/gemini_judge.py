import json

import httpx

from app.matching.providers.base import (
    JudgeCandidatePair,
    JudgeVerdict,
    MatchJudgeProvider,
    build_judge_prompt,
)


class GeminiMatchJudgeProvider(MatchJudgeProvider):
    provider_name = "gemini"
    estimated_cost_per_call_usd = 0.0002

    def __init__(
        self,
        api_key: str | None,
        model: str = "gemini-2.5-flash-lite",
        timeout_seconds: float = 5.0,
    ) -> None:
        self.api_key = api_key
        self.model = model
        self.timeout_seconds = timeout_seconds

    async def judge_pair(self, pair: JudgeCandidatePair) -> JudgeVerdict:
        if not self.api_key:
            return JudgeVerdict(
                is_match=False,
                confidence=0.0,
                reason="missing_gemini_api_key",
                estimated_cost_usd=0.0,
            )

        prompt = build_judge_prompt(pair)
        url = (
            f"https://generativelanguage.googleapis.com/v1beta/models/"
            f"{self.model}:generateContent"
        )
        headers = {"x-goog-api-key": self.api_key}
        payload = {
            "contents": [{"parts": [{"text": prompt}]}],
            "generationConfig": {
                "temperature": 0.0,
                "responseMimeType": "application/json",
            },
        }
        try:
            async with httpx.AsyncClient(timeout=self.timeout_seconds) as client:
                resp = await client.post(url, json=payload, headers=headers)
                resp.raise_for_status()
                body = resp.json()
            text = body["candidates"][0]["content"]["parts"][0]["text"]
            parsed = json.loads(text)
            return JudgeVerdict(
                is_match=bool(parsed.get("is_match", False)),
                confidence=float(parsed.get("confidence", 0.0)),
                reason=str(parsed.get("reason", "gemini_verdict")),
                estimated_cost_usd=self.estimated_cost_per_call_usd,
            )
        except Exception as exc:
            return JudgeVerdict(
                is_match=False,
                confidence=0.0,
                reason=f"gemini_error:{type(exc).__name__}",
                estimated_cost_usd=0.0,
            )

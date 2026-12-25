import json

import httpx

from app.matching.providers.base import (
    JudgeCandidatePair,
    JudgeVerdict,
    MatchJudgeProvider,
    build_judge_prompt,
)


class OpenAIMatchJudgeProvider(MatchJudgeProvider):
    provider_name = "openai"
    estimated_cost_per_call_usd = 0.0002

    def __init__(
        self,
        api_key: str | None,
        model: str = "gpt-4.1-nano",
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
                reason="missing_openai_api_key",
                estimated_cost_usd=0.0,
            )

        prompt = build_judge_prompt(pair)
        payload = {
            "model": self.model,
            "temperature": 0.0,
            "response_format": {"type": "json_object"},
            "messages": [{"role": "user", "content": prompt}],
        }
        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }
        try:
            async with httpx.AsyncClient(timeout=self.timeout_seconds) as client:
                resp = await client.post(
                    "https://api.openai.com/v1/chat/completions",
                    json=payload,
                    headers=headers,
                )
                resp.raise_for_status()
                body = resp.json()
            content = body["choices"][0]["message"]["content"]
            parsed = json.loads(content)
            return JudgeVerdict(
                is_match=bool(parsed.get("is_match", False)),
                confidence=float(parsed.get("confidence", 0.0)),
                reason=str(parsed.get("reason", "openai_verdict")),
                estimated_cost_usd=self.estimated_cost_per_call_usd,
            )
        except Exception as exc:
            return JudgeVerdict(
                is_match=False,
                confidence=0.0,
                reason=f"openai_error:{type(exc).__name__}",
                estimated_cost_usd=0.0,
            )

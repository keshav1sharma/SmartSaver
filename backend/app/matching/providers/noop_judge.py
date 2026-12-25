from app.matching.providers.base import JudgeCandidatePair, JudgeVerdict, MatchJudgeProvider


class NoopMatchJudgeProvider(MatchJudgeProvider):
    provider_name = "noop"
    estimated_cost_per_call_usd = 0.0

    async def judge_pair(self, pair: JudgeCandidatePair) -> JudgeVerdict:
        return JudgeVerdict(
            is_match=False,
            confidence=0.0,
            reason="noop_judge",
            estimated_cost_usd=0.0,
        )

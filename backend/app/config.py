import os
from functools import lru_cache

from dotenv import load_dotenv

load_dotenv()


class Settings:
    SUPABASE_URL: str = os.environ["SUPABASE_URL"]
    SUPABASE_KEY: str = os.environ["SUPABASE_KEY"]
    GROQ_API_KEY: str = os.environ["GROQ_API_KEY"]
    GROQ_VISION_MODEL: str = os.getenv("GROQ_VISION_MODEL", "qwen/qwen3.8-27b")
    GROQ_TEXT_MODEL: str = os.getenv("GROQ_TEXT_MODEL", "openai/gpt-oss-120b")
    # Absolute INR amount above which a line item (in a category with no spend
    # history) or a whole receipt is flagged as unusually high. Covers new users.
    ANOMALY_ABSOLUTE_THRESHOLD: float = float(os.getenv("ANOMALY_ABSOLUTE_THRESHOLD", "20000"))


@lru_cache
def get_settings() -> Settings:
    return Settings()

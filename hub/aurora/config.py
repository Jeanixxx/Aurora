from dataclasses import dataclass, field


@dataclass
class Config:
    timezone: str = "America/Mexico_City"
    model: str = "claude-haiku-5-5"
    excluded_apps: set[str] = field(default_factory=set)
    excluded_chats: set[str] = field(default_factory=set)

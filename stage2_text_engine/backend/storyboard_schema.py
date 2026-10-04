"""
分镜脚本结构化输出模板与校验
"""
from typing import Any, Dict, List, Optional
from pydantic import BaseModel, Field


class StoryboardShot(BaseModel):
    """单个分镜镜头"""
    shot_id: int = Field(description="镜头序号，从1开始")
    shot_type: str = Field(default="正片", description="镜头类型：片头/正片/片尾")
    duration: str = Field(description="镜头时长，如'3s'")
    duration_seconds: float = Field(gt=0, description="校正后的镜头时长秒数")
    start_time: str = Field(default="", description="镜头起始时间码，如00:00")
    end_time: str = Field(default="", description="镜头结束时间码，如00:03")
    scene_type: str = Field(description="景别：远景/全景/中景/近景/特写")
    visual_description: str = Field(description="画面描述，包含构图、色彩、动作")
    narration: str = Field(description="旁白/台词/字幕")
    copywriting: str = Field(description="只属于当前镜头的独立文案")
    subtitle: str = Field(default="", description="中文字幕||English subtitle")
    subtitle_zh: str = Field(min_length=1, description="中文字幕")
    subtitle_en: str = Field(min_length=1, description="英文字幕")
    emotion: str = Field(default="自然", description="配音情绪")
    camera_movement: str = Field(default="固定", description="镜头运动")
    bgm_style: str = Field(description="配乐风格描述")
    transition: str = Field(default="切", description="转场方式")
    transition_duration_ms: int = 40
    transition_note: str = ""
    search_query: str = ""
    rag_source_ids: List[str] = Field(default_factory=list)
    continuity: Dict[str, Any] = Field(default_factory=dict)
    prompt: str = Field(default="", description="AI视频生成提示词（片头片尾必填）")
    candidate_images: List[dict] = Field(default_factory=list, description="分镜匹配的候选图片")


class GenerateRequest(BaseModel):
    """文案分镜生成请求"""
    aspect_ratio: str = Field(default="16:9", pattern=r"^(16:9|9:16|1:1)$")
    city: str = Field(description="浙江地级市名称")
    scenic_spot: Optional[str] = Field(default="", description="具体景区名称")
    theme: str = Field(description="主题：自然风光/人文历史/非遗文化/美食/综合")
    target_audience: str = Field(description="目标人群")
    video_style: str = Field(description="视频风格")
    duration: str = Field(description="视频时长：15s/30s/60s/90s/3min")
    custom_materials: Optional[str] = Field(default="", description="自定义补充素材")


class RagSource(BaseModel):
    """RAG检索来源"""
    material_name: str
    scene_type: str
    snippet: str
    source_id: str = ""
    source_uri: str = ""
    score: float = 0.0
    search_query: str = ""


class GenerateResponse(BaseModel):
    """文案分镜生成响应"""
    title: str = Field(description="视频标题")
    schema_version: str = "2.1"
    total_duration: str = Field(description="总时长")
    total_duration_seconds: float = Field(gt=0, description="总时长秒数")
    target_audience: str
    style: str
    city: str
    scenic_spot: str = ""
    copywriting: str = Field(description="完整宣传文案")
    bgm_style: str = ""
    storyboard: List[StoryboardShot] = Field(description="分镜脚本列表")
    rag_sources: List[RagSource] = Field(default_factory=list, description="RAG参考素材")


class SearchRequest(BaseModel):
    """素材检索请求"""
    query: str
    scene_type: Optional[str] = ""
    top_k: int = Field(default=5, ge=1, le=20)


class SearchResult(BaseModel):
    """单条检索结果"""
    material_name: str
    scene_type: str
    content: str
    image_paths: List[str] = Field(default_factory=list)

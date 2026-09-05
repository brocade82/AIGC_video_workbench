"""
分镜脚本结构化输出模板与校验
"""
from typing import List, Optional
from pydantic import BaseModel, Field


class StoryboardShot(BaseModel):
    """单个分镜镜头"""
    shot_id: int = Field(description="镜头序号，从1开始")
    duration: str = Field(description="镜头时长，如'3s'")
    scene_type: str = Field(description="景别：远景/全景/中景/近景/特写")
    visual_description: str = Field(description="画面描述，包含构图、色彩、动作")
    narration: str = Field(description="旁白/台词/字幕")
    bgm_style: str = Field(description="配乐风格描述")
    transition: str = Field(default="切", description="转场方式")


class GenerateRequest(BaseModel):
    """文案分镜生成请求"""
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


class GenerateResponse(BaseModel):
    """文案分镜生成响应"""
    title: str = Field(description="视频标题")
    total_duration: str = Field(description="总时长")
    target_audience: str
    style: str
    city: str
    scenic_spot: str = ""
    copywriting: str = Field(description="完整宣传文案")
    storyboard: List[StoryboardShot] = Field(description="分镜脚本列表")
    rag_sources: List[RagSource] = Field(default_factory=list, description="RAG参考素材")


class PosterRequest(BaseModel):
    """海报文案生成请求"""
    city: str
    scenic_spot: Optional[str] = ""
    theme: str
    style: str = Field(default="国风", description="海报风格")
    custom_materials: Optional[str] = ""


class PosterResponse(BaseModel):
    """海报文案生成响应"""
    headline: str = Field(description="主标题")
    subtitle: str = Field(description="副标题")
    body: str = Field(description="正文描述")
    tagline: str = Field(description="底部标语")
    style_keywords: List[str] = Field(description="风格关键词")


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

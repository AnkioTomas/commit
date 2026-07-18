package net.ankio.commit.ai

/**
 * 用户点 Stop / 进度条取消时抛出，表示主动中断，不是业务错误。
 */
class AiCancelledException : RuntimeException("Cancelled")

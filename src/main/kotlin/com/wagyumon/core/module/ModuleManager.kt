package com.wagyumon.core.module

import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager

object ModuleManager {
    private val modules = linkedMapOf<String, WagyumonModule>()

    val all: Collection<WagyumonModule> get() = modules.values

    /** 활성화된 모듈만 (설정 기준) */
    val enabled: List<WagyumonModule> get() = modules.values.filter { isEnabled(it) }

    fun register(vararg toRegister: WagyumonModule) {
        for (module in toRegister) {
            require(module.id !in modules) { "중복된 모듈 id: ${module.id}" }
            modules[module.id] = module
        }
    }

    fun isEnabled(module: WagyumonModule): Boolean =
        ConfigManager.isModuleEnabled(module.id, module.defaultEnabled)

    fun initialize() {
        for (module in modules.values) {
            try {
                module.onInitialize()
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("모듈 초기화 실패: {}", module.id, e)
            }
        }
        ConfigManager.save() // 새 모듈의 기본 활성화 값을 config 에 기록
        Wagyumon.LOGGER.info("모듈 {}개 등록 (활성: {})", modules.size, enabled.joinToString { it.id })
    }

    /** 활성 모듈 각각에 대해 실행하고, 한 모듈의 예외가 다른 모듈에 영향을 주지 않도록 격리한다. */
    inline fun forEachEnabled(action: String, block: (WagyumonModule) -> Unit) {
        for (module in enabled) {
            try {
                block(module)
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("모듈 {} 의 {} 처리 중 오류", module.id, action, e)
            }
        }
    }
}

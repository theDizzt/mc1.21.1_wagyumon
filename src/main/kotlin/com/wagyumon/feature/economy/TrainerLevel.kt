package com.wagyumon.feature.economy

import com.wagyumon.core.data.UserDatabase
import java.util.UUID

/**
 * 트레이너(유저) 레벨·경험치 저장소 (`players.db` trainer_exp). 바닐라 경험치와 별개.
 * 3단계(경험치 획득처·바닐라 경험치 바 표시·바닐라 경험치 차단) 전까지는 조회·관리자 수정만 쓴다.
 */
object TrainerLevel {
    fun exp(uuid: UUID): Long = UserDatabase.trainerExp(uuid)
    fun level(uuid: UUID): Int = LevelCurve.level(exp(uuid))

    /** 경험치 추가 (최대치에서 멈춤). 올라간 레벨 수를 돌려준다. */
    fun add(uuid: UUID, amount: Long): Int {
        if (amount <= 0) return 0
        val old = exp(uuid)
        val new = if (amount >= LevelCurve.MAX_EXP - old) LevelCurve.MAX_EXP else old + amount
        UserDatabase.setTrainerExp(uuid, new)
        return LevelCurve.level(new) - LevelCurve.level(old)
    }

    /** "Lv.12 (340 / 469)" */
    fun describe(exp: Long): String {
        val level = LevelCurve.level(exp)
        val (now, need) = LevelCurve.progress(exp)
        return if (need == 0L) "Lv.$level (최대)" else "Lv.$level (%,d / %,d)".format(now, need)
    }
}

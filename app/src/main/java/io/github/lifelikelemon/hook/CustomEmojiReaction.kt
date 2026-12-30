/*
 * QAuxiliary - An Xposed module for QQ/TIM
 * Copyright (C) 2019-2026 QAuxiliary developers
 * https://github.com/cinit/QAuxiliary
 *
 * This software is an opensource software: you can redistribute it
 * and/or modify it under the terms of the General Public License
 * as published by the Free Software Foundation; either
 * version 3 of the License, or any later version as published
 * by QAuxiliary contributors.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the General Public License for more details.
 *
 * You should have received a copy of the General Public License
 * along with this software.
 * If not, see
 * <https://github.com/cinit/QAuxiliary/blob/master/LICENSE.md>.
 */

package io.github.lifelikelemon.hook

import com.xiaoniu.dispatcher.ComponentType
import com.xiaoniu.dispatcher.OnMenuBuilder
import com.xiaoniu.util.ContextUtils
import io.github.qauxv.R
import io.github.qauxv.base.annotation.FunctionHookEntry
import io.github.qauxv.base.annotation.UiItemAgentEntry
import io.github.qauxv.dsl.FunctionEntryRouter
import io.github.qauxv.hook.CommonSwitchFunctionHook
import io.github.qauxv.util.CustomMenu
import io.github.qauxv.util.QQVersion
import io.github.qauxv.util.dexkit.AbstractQQCustomMenuItem
import io.github.qauxv.util.requireRangeQQVersion
import io.github.qauxv.util.xpcompat.XC_MethodHook
import io.github.qauxv.util.xpcompat.XposedHelpers

@FunctionHookEntry
@UiItemAgentEntry
object CustomEmojiReaction : CommonSwitchFunctionHook(
    targets = arrayOf(AbstractQQCustomMenuItem)
), OnMenuBuilder {

    override val name = "自选表情回应"
    override val description = "长按聊天消息，点“自选回应”选择 QQ 表情或单个 Emoji，长按表情可收藏"
    override val uiItemLocation = FunctionEntryRouter.Locations.Auxiliary.MESSAGE_CATEGORY
    // The reaction selection callback and adapter names are specific to this QQ build.
    override val isAvailable = requireRangeQQVersion(QQVersion.QQ_9_3_50, QQVersion.QQ_9_3_50)
    override val targetComponentTypes = arrayOf(
        ComponentType.TYPE_TEXT, ComponentType.TYPE_PIC, ComponentType.TYPE_MIX,
        ComponentType.TYPE_REPLY, ComponentType.TYPE_VIDEO, ComponentType.TYPE_FILE,
        ComponentType.TYPE_MARKET_FACE, ComponentType.TYPE_PTT, ComponentType.TYPE_ANI_STICKER,
    )

    private const val MENU_TAG = "io.github.lifelikelemon.hook.CustomEmojiReaction"

    override fun initOnce() = true

    override fun onGetMenuNt(msg: Any, componentType: String, param: XC_MethodHook.MethodHookParam) {
        if (!isEnabled || !isAvailable) return
        val items = param.result as? List<*> ?: return
        // A parent component may copy the list before the next menu callback.
        if (items.isEmpty() || items.any {
                it != null && XposedHelpers.getAdditionalInstanceField(it, MENU_TAG) == true
            }) return
        val item = CustomMenu.createItemIconNt(
            msg, "自选回应", R.drawable.ic_item_reaction, R.id.item_custom_emoji_reaction
        ) {
            ReactionPicker.open(ContextUtils.getCurrentActivity(), msg)
        }
        XposedHelpers.setAdditionalInstanceField(item, MENU_TAG, true)
        param.result = listOf(item) + items
    }
}

package com.healthcare.kallo.service.game.impl;

import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import com.healthcare.kallo.service.game.BadgeRule;
import com.healthcare.kallo.service.game.BadgeRuleContext;
import org.springframework.stereotype.Component;

@Component
public class ActiveMinutesTotalRule implements BadgeRule {
  @Override public BadgeRuleType type() { return BadgeRuleType.ACTIVE_MINUTES_TOTAL; }
  @Override public boolean isSatisfied(BadgeRuleContext context, Badge badge) {
    return BadgeRuleSupport.atLeast(context.activeMinutesTotal(), badge);
  }
}

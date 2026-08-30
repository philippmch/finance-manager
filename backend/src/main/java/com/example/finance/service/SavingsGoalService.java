package com.example.finance.service;

import com.example.finance.exception.ApiException;
import com.example.finance.model.Account;
import com.example.finance.model.SavingsGoal;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.SavingsGoalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
public class SavingsGoalService {
    private final SavingsGoalRepository goals;
    private final AccountRepository accounts;
    public SavingsGoalService(SavingsGoalRepository goals, AccountRepository accounts) { this.goals = goals; this.accounts = accounts; }
    @Transactional(readOnly = true) public List<SavingsGoal> list(boolean includeArchived) { return includeArchived ? goals.findAllByOrderByTargetDateAscNameAsc() : goals.findByArchivedFalseOrderByTargetDateAscNameAsc(); }
    @Transactional(readOnly = true) public SavingsGoal get(long id) { return goals.findById(id).orElseThrow(() -> ApiException.notFound("Savings goal " + id + " was not found")); }
    @Transactional public SavingsGoal create(SavingsGoal goal) { goal.setId(null); goal.setArchived(false); normalize(goal); link(goal); return goals.save(goal); }
    @Transactional public SavingsGoal update(long id, SavingsGoal incoming) { SavingsGoal existing = get(id); normalize(incoming); link(incoming); existing.setName(incoming.getName()); existing.setTargetAmount(incoming.getTargetAmount()); existing.setCurrentAmount(incoming.getCurrentAmount()); existing.setTargetDate(incoming.getTargetDate()); existing.setAccountId(incoming.getAccountId()); existing.setColor(incoming.getColor()); existing.setNotes(incoming.getNotes()); /* archive state changes only via dedicated endpoints */ return goals.save(existing); }
    @Transactional public void archive(long id) { SavingsGoal goal = get(id); goal.setArchived(true); goals.save(goal); }
    @Transactional public SavingsGoal restore(long id) { SavingsGoal goal = get(id); goal.setArchived(false); return goals.save(goal); }
    public BigDecimal progress(SavingsGoal goal) { return goal.getTargetAmount().signum() == 0 ? BigDecimal.ZERO : goal.getCurrentAmount().multiply(BigDecimal.valueOf(100)).divide(goal.getTargetAmount(), 2, RoundingMode.HALF_UP); }
    private void normalize(SavingsGoal g) { if (g.getName() != null) g.setName(g.getName().trim()); if (g.getNotes() != null) g.setNotes(g.getNotes().trim()); if (g.getTargetAmount() == null || g.getTargetAmount().signum() <= 0) throw ApiException.badRequest("Target amount must be greater than zero"); if (g.getCurrentAmount() == null || g.getCurrentAmount().signum() < 0) throw ApiException.badRequest("Current amount cannot be negative"); }
    private void link(SavingsGoal g) { if (g.getAccountId() != null) accounts.findById(g.getAccountId()).filter(a -> !a.isArchived()).orElseThrow(() -> ApiException.badRequest("Account is missing or archived")); }
}

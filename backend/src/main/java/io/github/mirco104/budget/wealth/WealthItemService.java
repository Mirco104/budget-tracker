package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Real assets and debts of the signed-in user with their dated values (R68). */
@Service
public class WealthItemService {

    private static final Set<WealthItemClass> REAL_CLASSES =
            Set.of(WealthItemClass.PROPERTY, WealthItemClass.VEHICLE, WealthItemClass.OTHER);
    private static final Set<WealthItemClass> DEBT_CLASSES = Set.of(WealthItemClass.LOAN, WealthItemClass.OTHER);

    private final WealthItemRepository itemRepository;
    private final WealthValueRepository valueRepository;
    private final CurrentUser currentUser;
    private final Clock clock;

    public WealthItemService(WealthItemRepository itemRepository, WealthValueRepository valueRepository,
            CurrentUser currentUser, Clock clock) {
        this.itemRepository = itemRepository;
        this.valueRepository = valueRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** R68: a new real asset or debt with its first value (for a debt the remaining debt), dated today without a date. */
    public record CreateItemRequest(
            @NotNull(message = "Bitte Sachwert oder Schuld wählen.")
            WealthItemKind kind,
            @NotBlank(message = "Der Name ist Pflicht.")
            @Size(max = 100, message = "Der Name darf höchstens 100 Zeichen lang sein.")
            String name,
            @NotNull(message = "Bitte eine Art wählen.")
            WealthItemClass itemClass,
            Long linkedItemId,
            @NotNull(message = "Bitte einen Wert eintragen.")
            @PositiveOrZero(message = "Der Wert darf nicht negativ sein.")
            @Digits(integer = 17, fraction = 2, message = "Der Wert hat höchstens 2 Nachkommastellen.")
            BigDecimal value,
            LocalDate valueDate) {
    }

    public record UpdateItemRequest(
            @NotBlank(message = "Der Name ist Pflicht.")
            @Size(max = 100, message = "Der Name darf höchstens 100 Zeichen lang sein.")
            String name,
            @NotNull(message = "Bitte eine Art wählen.")
            WealthItemClass itemClass,
            Long linkedItemId) {
    }

    /** R68: every change of a value is a new value; a second value on the same day replaces the first. */
    public record ValueRequest(
            @NotNull(message = "Bitte ein Datum wählen.")
            LocalDate date,
            @NotNull(message = "Bitte einen Wert eintragen.")
            @PositiveOrZero(message = "Der Wert darf nicht negativ sein.")
            @Digits(integer = 17, fraction = 2, message = "Der Wert hat höchstens 2 Nachkommastellen.")
            BigDecimal amount) {
    }

    public record ValueLine(long id, LocalDate date, BigDecimal amount) {
    }

    /** value and valueDate: the last value on or before today (R68). */
    public record ItemResponse(long id, WealthItemKind kind, String name, WealthItemClass itemClass,
            Long linkedItemId, String linkedItemName, BigDecimal value, LocalDate valueDate, List<ValueLine> values) {
    }

    @Transactional(readOnly = true)
    public List<ItemResponse> findAll() {
        return itemRepository.findByOwnerOrderByNameAsc(currentUser.get()).stream().map(this::response).toList();
    }

    @Transactional(readOnly = true)
    public ItemResponse find(long id) {
        return response(load(id));
    }

    @Transactional
    public ItemResponse create(CreateItemRequest request) {
        User owner = currentUser.get();
        WealthItem item = new WealthItem(owner, request.kind());
        item.update(request.name().trim(), checkClass(request.kind(), request.itemClass()),
                linked(request.kind(), request.linkedItemId(), null));
        itemRepository.save(item);
        LocalDate date = request.valueDate() == null ? LocalDate.now(clock) : request.valueDate();
        checkDate(date, "valueDate");
        valueRepository.save(new WealthValue(owner, item, date, money(request.value())));
        return response(item);
    }

    @Transactional
    public ItemResponse update(long id, UpdateItemRequest request) {
        WealthItem item = load(id);
        item.update(request.name().trim(), checkClass(item.getKind(), request.itemClass()),
                linked(item.getKind(), request.linkedItemId(), item.getId()));
        return response(item);
    }

    @Transactional
    public void delete(long id) {
        WealthItem item = load(id);
        itemRepository.unlink(item);
        valueRepository.deleteByItem(item);
        itemRepository.delete(item);
    }

    @Transactional
    public ItemResponse addValue(long id, ValueRequest request) {
        WealthItem item = load(id);
        checkDate(request.date(), "date");
        valueRepository.findByItemAndDate(item, request.date()).ifPresentOrElse(
                value -> value.setAmount(money(request.amount())),
                () -> valueRepository.save(new WealthValue(currentUser.get(), item, request.date(),
                        money(request.amount()))));
        return response(item);
    }

    /** The last value of an item cannot go; an item always has one. */
    @Transactional
    public ItemResponse deleteValue(long id, long valueId) {
        WealthItem item = load(id);
        WealthValue value = valueRepository.findByIdAndItem(valueId, item)
                .orElseThrow(() -> new NotFoundException("Wert " + valueId + " wurde nicht gefunden."));
        if (valueRepository.findByItemOrderByDateAsc(item).size() <= 1) {
            throw new io.github.mirco104.budget.common.ConflictException("Der letzte Wert lässt sich nicht löschen.");
        }
        valueRepository.delete(value);
        return response(item);
    }

    private ItemResponse response(WealthItem item) {
        List<WealthValue> values = valueRepository.findByItemOrderByDateAsc(item);
        LocalDate today = LocalDate.now(clock);
        WealthValue current = values.stream().filter(v -> !v.getDate().isAfter(today)).reduce((a, b) -> b).orElse(null);
        WealthItem linked = item.getLinkedItem();
        return new ItemResponse(item.getId(), item.getKind(), item.getName(), item.getItemClass(),
                linked == null ? null : linked.getId(), linked == null ? null : linked.getName(),
                current == null ? BigDecimal.ZERO.setScale(2) : current.getAmount(),
                current == null ? null : current.getDate(),
                values.stream().map(v -> new ValueLine(v.getId(), v.getDate(), v.getAmount())).toList());
    }

    private WealthItem load(long id) {
        return itemRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Eintrag " + id + " wurde nicht gefunden."));
    }

    private static WealthItemClass checkClass(WealthItemKind kind, WealthItemClass itemClass) {
        Set<WealthItemClass> allowed = kind == WealthItemKind.REAL ? REAL_CLASSES : DEBT_CLASSES;
        if (!allowed.contains(itemClass)) {
            throw new InvalidFieldException("itemClass", "Diese Art passt nicht.");
        }
        return itemClass;
    }

    /** R68: only a debt can belong to a real asset of the same user. */
    private WealthItem linked(WealthItemKind kind, Long linkedItemId, Long selfId) {
        if (linkedItemId == null) {
            return null;
        }
        if (kind != WealthItemKind.DEBT || linkedItemId.equals(selfId)) {
            throw new InvalidFieldException("linkedItemId", "Nur eine Schuld kann zu einem Sachwert gehören.");
        }
        WealthItem linked = itemRepository.findByIdAndOwner(linkedItemId, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException("linkedItemId", "Der Sachwert existiert nicht."));
        if (linked.getKind() != WealthItemKind.REAL) {
            throw new InvalidFieldException("linkedItemId", "Nur eine Schuld kann zu einem Sachwert gehören.");
        }
        return linked;
    }

    private void checkDate(LocalDate date, String field) {
        if (date.isAfter(LocalDate.now(clock))) {
            throw new InvalidFieldException(field, "Das Datum darf nicht in der Zukunft liegen.");
        }
    }

    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}

const orderForm = document.querySelector("[data-order-form]");

if (orderForm) {
  const material = orderForm.querySelector("#materialId");
  const mass = orderForm.querySelector("#grams");
  const unknown = orderForm.querySelector("#massUnknown");
  const estimate = orderForm.querySelector("#estimated-cost");
  const warning = orderForm.querySelector("[data-stock-warning]");
  const available = warning.querySelector("[data-available-stock]");
  const money = new Intl.NumberFormat("uk-UA", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
  const integer = new Intl.NumberFormat("uk-UA");

  function updateEstimate() {
    mass.required = !unknown.checked;
    mass.disabled = unknown.checked;

    const selection = material.selectedOptions[0];
    const grams = mass.valueAsNumber;
    const canEstimate = !unknown.checked && Boolean(selection?.value) && Number.isInteger(grams) && mass.validity.valid;
    if (canEstimate) {
      const rate = Math.round(Number(selection.dataset.pricePerKg) * 100);
      // Positive integer kopecks per kilogram, rounded half up after converting grams.
      const kopecks = Math.floor((rate * grams + 500) / 1000);
      estimate.value = money.format(kopecks / 100) + " ₴";
    } else {
      estimate.value = unknown.checked ? "Ціна після уточнення" : "Оберіть матеріал і вкажіть масу.";
    }

    const stock = Number(selection?.dataset.stockGrams);
    const shortage = canEstimate && grams > stock;
    if (shortage) {
      available.textContent = integer.format(stock) + " г";
    }
    warning.hidden = !shortage;
  }

  for (const control of [material, unknown]) {
    control.addEventListener("change", updateEstimate);
  }
  mass.addEventListener("input", updateEstimate);
  orderForm.addEventListener("submit", () => {
    if (!unknown.checked && Number.isInteger(mass.valueAsNumber)) {
      mass.value = String(mass.valueAsNumber);
    }
  });
  window.addEventListener("pageshow", updateEstimate);
  updateEstimate();
}

const deleteTrigger = document.querySelector("[data-delete-trigger]");
const deleteConfirmation = document.querySelector("#delete-confirmation");

if (deleteTrigger && typeof deleteConfirmation?.showModal === "function") {
  deleteTrigger.addEventListener("click", (event) => {
    if (deleteConfirmation.open || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return;
    }
    event.preventDefault();
    deleteConfirmation.showModal();
  });
}

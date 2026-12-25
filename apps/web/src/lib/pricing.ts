import { COMPARE_STORE_IDS, STORE_METADATA } from "../data/catalog";
import type {
  BasketItem,
  CompareStoreId,
  FeeSlabs,
  SplitCartPlan,
  StoreBasketBreakdown,
  StoreConfigSummary,
  StoreOffer,
} from "../types/domain";

export const SPLIT_CART_MIN_SAVINGS_PAISE = 1000;

export function formatRupees(paise: number): string {
  const isNegative = paise < 0;
  const absPaise = Math.abs(Math.round(paise));
  const rupees = Math.floor(absPaise / 100);
  const rem = absPaise % 100;
  const formatted =
    rem === 0
      ? `₹${rupees.toLocaleString("en-IN")}`
      : `₹${rupees.toLocaleString("en-IN")}.${String(rem).padStart(2, "0")}`;
  return isNegative ? `-${formatted}` : formatted;
}

export function calculateUnitPricePaise(offer: StoreOffer): number {
  if (offer.packGramsOrMl <= 0) {
    return offer.pricePaise;
  }
  if (offer.unitKind === "pc") {
    return Math.round(offer.pricePaise / offer.packGramsOrMl);
  }
  return Math.round((offer.pricePaise * 100) / offer.packGramsOrMl);
}

export function formatUnitPrice(offer: StoreOffer): string {
  const unitPaise = calculateUnitPricePaise(offer);
  const suffix = offer.unitKind === "pc" ? "/pc" : `/100${offer.unitKind}`;
  return `${formatRupees(unitPaise)}${suffix}`;
}

export function findBestOfferStore(
  offers: Record<CompareStoreId, StoreOffer>
): CompareStoreId {
  let bestStore: CompareStoreId = COMPARE_STORE_IDS[0];
  let bestUnitPaise = Number.MAX_SAFE_INTEGER;

  for (const storeId of COMPARE_STORE_IDS) {
    const offer = offers[storeId];
    if (!offer.inStock) {
      continue;
    }
    const unitPaise = calculateUnitPricePaise(offer);
    if (unitPaise < bestUnitPaise) {
      bestUnitPaise = unitPaise;
      bestStore = storeId;
    }
  }

  return bestStore;
}

export function calculateStoreFeeBreakdown(
  subtotalPaise: number,
  feeSlabs: FeeSlabs,
  storeId: CompareStoreId,
  itemCount: number,
  missingItemCount: number
): StoreBasketBreakdown {
  if (subtotalPaise <= 0 || itemCount <= 0) {
    return {
      storeId,
      storeName: STORE_METADATA[storeId].displayName,
      subtotalPaise: 0,
      deliveryFeePaise: 0,
      smallCartFeePaise: 0,
      handlingFeePaise: 0,
      totalPaise: 0,
      freeDeliveryGapPaise: feeSlabs.freeDeliveryThresholdPaise,
      belowMinOrder: false,
      missingItemCount,
      itemCount: 0,
    };
  }

  const deliveryFeePaise =
    subtotalPaise >= feeSlabs.freeDeliveryThresholdPaise
      ? 0
      : feeSlabs.baseDeliveryFeePaise;

  const smallCartFeePaise =
    subtotalPaise < feeSlabs.smallCartThresholdPaise
      ? feeSlabs.smallCartFeePaise
      : 0;

  const handlingFeePaise = feeSlabs.handlingFeePaise;

  const totalPaise =
    subtotalPaise + deliveryFeePaise + smallCartFeePaise + handlingFeePaise;

  const freeDeliveryGapPaise = Math.max(
    0,
    feeSlabs.freeDeliveryThresholdPaise - subtotalPaise
  );

  return {
    storeId,
    storeName: STORE_METADATA[storeId].displayName,
    subtotalPaise,
    deliveryFeePaise,
    smallCartFeePaise,
    handlingFeePaise,
    totalPaise,
    freeDeliveryGapPaise,
    belowMinOrder: subtotalPaise < feeSlabs.minOrderPaise,
    missingItemCount,
    itemCount,
  };
}

export function calculateStoreBasketTotal(
  items: BasketItem[],
  storeId: CompareStoreId,
  feeSlabs: FeeSlabs
): StoreBasketBreakdown {
  let subtotalPaise = 0;
  let itemCount = 0;
  let missingItemCount = 0;

  for (const item of items) {
    const offer = item.product.offers[storeId];
    if (!offer || !offer.inStock) {
      missingItemCount += item.quantity;
      continue;
    }
    subtotalPaise += offer.pricePaise * item.quantity;
    itemCount += item.quantity;
  }

  return calculateStoreFeeBreakdown(
    subtotalPaise,
    feeSlabs,
    storeId,
    itemCount,
    missingItemCount
  );
}

export function optimizeTwoStoreSplit(
  items: BasketItem[],
  configsByStore: Record<CompareStoreId, StoreConfigSummary>
): SplitCartPlan | null {
  if (items.length < 2) {
    return null;
  }

  const singleTotals = COMPARE_STORE_IDS.map((storeId) =>
    calculateStoreBasketTotal(items, storeId, configsByStore[storeId].feeSlabs)
  ).filter((b) => b.itemCount > 0 && b.missingItemCount === 0);

  if (singleTotals.length === 0) {
    return null;
  }

  const bestSingle = singleTotals.reduce((best, curr) =>
    curr.totalPaise < best.totalPaise ? curr : best
  );

  let bestPlan: SplitCartPlan | null = null;

  for (let i = 0; i < COMPARE_STORE_IDS.length; i += 1) {
    for (let j = i + 1; j < COMPARE_STORE_IDS.length; j += 1) {
      const storeA = COMPARE_STORE_IDS[i];
      const storeB = COMPARE_STORE_IDS[j];

      const legAItems: SplitCartPlan["primaryStore"]["items"] = [];
      const legBItems: SplitCartPlan["secondaryStore"]["items"] = [];
      let subtotalA = 0;
      let subtotalB = 0;
      let countA = 0;
      let countB = 0;
      let hasOosOnBoth = false;

      for (const item of items) {
        const offerA = item.product.offers[storeA];
        const offerB = item.product.offers[storeB];
        if (!offerA.inStock && !offerB.inStock) {
          hasOosOnBoth = true;
          break;
        }
        const priceA = offerA.inStock ? offerA.pricePaise : Number.MAX_SAFE_INTEGER;
        const priceB = offerB.inStock ? offerB.pricePaise : Number.MAX_SAFE_INTEGER;

        if (priceA <= priceB) {
          const lineTotal = offerA.pricePaise * item.quantity;
          subtotalA += lineTotal;
          countA += item.quantity;
          legAItems.push({
            productId: item.product.id,
            title: item.product.title,
            quantity: item.quantity,
            unitPricePaise: offerA.pricePaise,
            lineTotalPaise: lineTotal,
          });
        } else {
          const lineTotal = offerB.pricePaise * item.quantity;
          subtotalB += lineTotal;
          countB += item.quantity;
          legBItems.push({
            productId: item.product.id,
            title: item.product.title,
            quantity: item.quantity,
            unitPricePaise: offerB.pricePaise,
            lineTotalPaise: lineTotal,
          });
        }
      }

      if (hasOosOnBoth || legAItems.length === 0 || legBItems.length === 0) {
        continue;
      }

      const breakdownA = calculateStoreFeeBreakdown(
        subtotalA,
        configsByStore[storeA].feeSlabs,
        storeA,
        countA,
        0
      );
      const breakdownB = calculateStoreFeeBreakdown(
        subtotalB,
        configsByStore[storeB].feeSlabs,
        storeB,
        countB,
        0
      );

      const combinedTotalPaise = breakdownA.totalPaise + breakdownB.totalPaise;
      const savingsPaise = bestSingle.totalPaise - combinedTotalPaise;

      if (savingsPaise >= SPLIT_CART_MIN_SAVINGS_PAISE) {
        if (!bestPlan || savingsPaise > bestPlan.savingsPaise) {
          bestPlan = {
            primaryStore: {
              storeId: storeA,
              storeName: STORE_METADATA[storeA].displayName,
              items: legAItems,
              breakdown: breakdownA,
            },
            secondaryStore: {
              storeId: storeB,
              storeName: STORE_METADATA[storeB].displayName,
              items: legBItems,
              breakdown: breakdownB,
            },
            combinedTotalPaise,
            bestSingleStoreId: bestSingle.storeId,
            bestSingleStoreTotalPaise: bestSingle.totalPaise,
            savingsPaise,
          };
        }
      }
    }
  }

  return bestPlan;
}

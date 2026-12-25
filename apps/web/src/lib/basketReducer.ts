import type { BasketItem, ClusteredProduct } from "../types/domain";

export type BasketAction =
  | { type: "ADD_ITEM"; product: ClusteredProduct }
  | { type: "INCREMENT_ITEM"; productId: string }
  | { type: "DECREMENT_ITEM"; productId: string }
  | { type: "REMOVE_ITEM"; productId: string }
  | { type: "CLEAR_BASKET" };

export function basketReducer(
  state: BasketItem[],
  action: BasketAction
): BasketItem[] {
  switch (action.type) {
    case "ADD_ITEM": {
      const existing = state.find((item) => item.product.id === action.product.id);
      if (existing) {
        return state.map((item) =>
          item.product.id === action.product.id
            ? { ...item, quantity: item.quantity + 1 }
            : item
        );
      }
      return [...state, { product: action.product, quantity: 1 }];
    }
    case "INCREMENT_ITEM":
      return state.map((item) =>
        item.product.id === action.productId
          ? { ...item, quantity: item.quantity + 1 }
          : item
      );
    case "DECREMENT_ITEM":
      return state
        .map((item) =>
          item.product.id === action.productId
            ? { ...item, quantity: item.quantity - 1 }
            : item
        )
        .filter((item) => item.quantity > 0);
    case "REMOVE_ITEM":
      return state.filter((item) => item.product.id !== action.productId);
    case "CLEAR_BASKET":
      return [];
    default:
      return state;
  }
}

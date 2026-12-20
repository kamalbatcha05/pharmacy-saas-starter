export const roles = ['ADMIN', 'SHOP_ADMIN', 'PHARMACIST'] as const;
export type Role = typeof roles[number];
export function roleLabel(role: string) {
  return ({
    SUPERADMIN: 'Super Admin',
    ADMIN: 'Tenant Admin',
    SHOP_ADMIN: 'Shop Admin',
    PHARMACIST: 'Pharmacist',
  } as Record<string, string>)[role] || role;
}
export type User = {
  id: string; email: string; name: string; tenantId: string | null; tenantName: string | null;
  roles: string[]; shopIds: string[];
};
export type Tenant = {
  id: string; name: string; legalName: string | null; gstin: string | null; adminEmail: string | null; userCount: number;
};
export type Shop = {
  id: string; name: string; code: string; address: string | null; upiVpa: string | null;
  planName: string | null;
  startsOn: string | null; expiresOn: string | null;
  subscriptionStatus: 'ACTIVE' | 'LOCKED' | 'EXPIRED' | 'UNSUBSCRIBED' | 'PENDING';
};
export type ExpiringBatch = {
  shopId: string; shopName: string; medicineName: string; batchNumber: string;
  expiryDate: string; availableQuantity: number;
};
export type Medicine = {
  id: string; name: string; genericName: string | null; strength: string | null; dosageForm: string | null;
  packSize: string | null; hsnCode: string | null; gstPercent: number; prescriptionRequired: boolean;
  unitsPerPack: number; barcode: string; barcodeType: string;
};
export type InventoryBatch = {
  id: string; shopId: string; shopName: string; medicineId: string; medicineName: string; batchNumber: string;
  manufacturingDate: string | null; expiryDate: string; purchasePrice: number; sellingPrice: number; mrp: number;
  gstPercent: number; unitsPerPack: number; quantityReceived: number; availableQuantity: number; createdAt: string;
};
export type InventoryImport = {
  id: string; shopId: string; shopName: string; filename: string; rowCount: number;
  productsCreated: number; batchesCreated: number; unitsReceived: number;
  importedBy: string; importedByName: string; createdAt: string;
};
export type InventoryImportItem = {
  spreadsheetRow: number; productName: string; barcode: string;
  batchNumber: string; quantity: number; expiryDate: string;
};
export type InventoryImportDetail = { upload: InventoryImport; items: InventoryImportItem[] };
export type BarcodeLookup = { medicine: Medicine; availableQuantity: number; sellingPrice: number | null };
export type Workspace = {
  tenantId: string; tenantName: string; shopCount: number; activeShopCount: number; lockedShopCount: number;
  medicineCount: number; stockUnits: number; expiringBatchCount: number; shops: Shop[]; expiringBatches: ExpiringBatch[];
};
export type Page = 'dashboard' | 'shops' | 'reports' | 'team' | 'tenants' | 'products' | 'inventory' | 'pos';
export type SubscriptionForm = { planName: string; startsOn: string; expiresOn: string; locked: boolean };
export type MedicineForm = {
  name: string; genericName: string; strength: string; dosageForm: string; packSize: string;
  hsnCode: string; gstPercent: string; barcode: string; prescriptionRequired: boolean;
};
export type BatchForm = {
  shopId: string; medicineId: string; batchNumber: string; manufacturingDate: string; expiryDate: string;
  purchasePrice: string; sellingPrice: string; mrp: string; gstPercent: string; quantity: string;
};
export type SaleUnit = 'PACK' | 'STRIP' | 'TABLET';
export type CartItem = { medicineId: string; quantity: number; saleUnit: SaleUnit; batchId?: string };
export type SaleItem = {
  id: string; medicineId: string; productName: string; batchNumber: string; quantity: number;
  unitPrice: number; saleUnit: SaleUnit; unitsPerSale: number;
  gstPercent: number; subtotal: number; taxAmount: number; lineTotal: number;
};
export type Sale = {
  id: string; shopId: string; shopName: string; invoiceNumber: string;
  customerName: string | null; customerPhone: string | null;
  subtotal: number; taxAmount: number; totalAmount: number; paymentMethod: 'CASH' | 'UPI';
  paymentStatus: 'PAID' | 'PENDING' | 'CANCELLED'; upiUri: string | null; createdAt: string; items: SaleItem[];
};
export type SaleSummary = {
  id: string; shopId: string; invoiceNumber: string; customerName: string | null; customerPhone: string | null;
  totalAmount: number; paymentMethod: 'CASH' | 'UPI';
  paymentStatus: 'PAID' | 'PENDING' | 'CANCELLED'; createdAt: string;
};

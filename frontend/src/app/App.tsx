import { FormEvent, KeyboardEvent, useEffect, useState } from 'react';
import { BarChart3, Barcode, Building2, Check, ClipboardList, Download, Eye, FileSpreadsheet, LogOut, Minus, Package, Plus, Search, ShieldCheck, ShoppingCart, Store, Trash2, Upload, Users } from 'lucide-react';
import { QRCodeSVG } from 'qrcode.react';
import { api, downloadFile, uploadFile } from '../shared/api/client';
import { BarcodeSymbol } from '../shared/components/BarcodeSymbol';
import { subscriptionForm } from '../shared/lib/date';
import { roleLabel, roles } from '../shared/types';
import type {
  BarcodeLookup, BatchForm, ExpiringBatch, InventoryBatch, InventoryImport,
  CartItem, InventoryImportDetail, Medicine, MedicineForm, Page, Role, Sale, SaleSummary, SaleUnit, Shop,
  SubscriptionForm, Tenant, User, Workspace,
} from '../shared/types';

export default function App() {
  const [token, setToken] = useState('');
  const [user, setUser] = useState<User | null>(null);
  const [tenants, setTenants] = useState<Tenant[]>([]);
  const [members, setMembers] = useState<User[]>([]);
  const [medicines, setMedicines] = useState<Medicine[]>([]);
  const [inventoryBatches, setInventoryBatches] = useState<InventoryBatch[]>([]);
  const [inventoryImports, setInventoryImports] = useState<InventoryImport[]>([]);
  const [selectedImport, setSelectedImport] = useState<InventoryImportDetail | null>(null);
  const [inventoryFile, setInventoryFile] = useState<File | null>(null);
  const [workspace, setWorkspace] = useState<Workspace | null>(null);
  const [selectedTenantId, setSelectedTenantId] = useState('');
  const [selectedShopId, setSelectedShopId] = useState('');
  const [page, setPage] = useState<Page>('dashboard');
  const [subscriptionForms, setSubscriptionForms] = useState<Record<string, SubscriptionForm>>({});
  const [medicineForm, setMedicineForm] = useState<MedicineForm>({
    name: '', genericName: '', strength: '', dosageForm: '', packSize: '',
    hsnCode: '', gstPercent: '0', barcode: '', prescriptionRequired: false,
  });
  const [batchForm, setBatchForm] = useState<BatchForm>({
    shopId: '', medicineId: '', batchNumber: '', manufacturingDate: '', expiryDate: '',
    purchasePrice: '', sellingPrice: '', mrp: '', gstPercent: '0', quantity: '1',
  });
  const [barcodeInput, setBarcodeInput] = useState('');
  const [barcodeLookup, setBarcodeLookup] = useState<BarcodeLookup | null>(null);
  const [printingBarcode, setPrintingBarcode] = useState<Medicine | null>(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [loading, setLoading] = useState(false);
  const [login, setLogin] = useState({ email: '', password: '', tenantId: '' });
  const [tenantForm, setTenantForm] = useState({
    name: '', legalName: '', gstin: '', adminName: '', adminEmail: '', adminPassword: '',
  });
  const [shopForm, setShopForm] = useState({ name: '', code: '', address: '', upiVpa: '' });
  const [shopPaymentForms, setShopPaymentForms] = useState<Record<string, string>>({});
  const [memberForm, setMemberForm] = useState({
    name: '', email: '', password: '', roles: ['PHARMACIST'] as Role[], shopIds: [] as string[],
  });
  const [editingUserId, setEditingUserId] = useState<string | null>(null);
  const [cart, setCart] = useState<CartItem[]>([]);
  const [posSearch, setPosSearch] = useState('');
  const [posBarcode, setPosBarcode] = useState('');
  const [posCustomer, setPosCustomer] = useState({ name: '', phone: '' });
  const [paymentMethod, setPaymentMethod] = useState<'CASH' | 'UPI'>('CASH');
  const [recentSales, setRecentSales] = useState<SaleSummary[]>([]);
  const [selectedSale, setSelectedSale] = useState<Sale | null>(null);
  const [printingSale, setPrintingSale] = useState<Sale | null>(null);

  const isSuperAdmin = user?.roles.includes('SUPERADMIN') ?? false;
  const isTenantAdmin = user?.roles.includes('ADMIN') ?? false;
  const canUsePos = !isSuperAdmin && (isTenantAdmin
    || user?.roles.some(role => role === 'SHOP_ADMIN' || role === 'PHARMACIST') === true);
  const canManageStock = isTenantAdmin;
  const activeShops = workspace?.shops.filter(shop => shop.subscriptionStatus === 'ACTIVE') ?? [];
  const posShops = activeShops.filter(shop => isTenantAdmin || user?.shopIds.includes(shop.id));
  const posShop = posShops.find(shop => shop.id === selectedShopId) || posShops[0];
  const receivingMedicine = medicines.find(medicine => medicine.id === batchForm.medicineId);
  const receiveUnit = (receivingMedicine?.unitsPerPack || 1) > 1 ? 'strip' : 'pack';

  useEffect(() => {
    if (!user || !token) return;
    let active = true;
    async function load() {
      try {
        if (isSuperAdmin) {
          const tenantList = await api<Tenant[]>('/api/v1/tenants', { token });
          if (!active) return;
          setTenants(tenantList);
          const tenantId = selectedTenantId || tenantList[0]?.id || '';
          if (!selectedTenantId && tenantId) {
            setSelectedTenantId(tenantId);
            return;
          }
          if (tenantId) {
            const tenantQuery = `tenantId=${encodeURIComponent(tenantId)}`;
            const [result, productList, batches, imports] = await Promise.all([
              api<Workspace>(`/api/v1/workspace?${tenantQuery}`, { token }),
              api<Medicine[]>(`/api/v1/medicines?${tenantQuery}`, { token }),
              api<InventoryBatch[]>(`/api/v1/inventory/batches?${tenantQuery}`, { token }),
              api<InventoryImport[]>(`/api/v1/inventory/batches/imports?${tenantQuery}`, { token }),
            ]);
            if (active) {
              setWorkspace(result);
              setMedicines(productList);
              setInventoryBatches(batches);
              setInventoryImports(imports);
              setSelectedImport(null);
              const activeShop = result.shops.find(shop => shop.subscriptionStatus === 'ACTIVE');
              if (!result.shops.some(shop =>
                shop.id === selectedShopId && shop.subscriptionStatus === 'ACTIVE')) {
                setSelectedShopId(activeShop?.id || '');
              }
            }
          } else {
            setWorkspace(null);
            setMedicines([]);
            setInventoryBatches([]);
            setInventoryImports([]);
            setSelectedImport(null);
          }
        } else {
          const [result, productList, batches, imports] = await Promise.all([
            api<Workspace>('/api/v1/workspace', { token }),
            api<Medicine[]>('/api/v1/medicines', { token }),
            api<InventoryBatch[]>('/api/v1/inventory/batches', { token }),
            api<InventoryImport[]>('/api/v1/inventory/batches/imports', { token }),
          ]);
          const team = isTenantAdmin ? await api<User[]>('/api/v1/users', { token }) : [];
          if (active) {
            setWorkspace(result);
            setMembers(team);
            setMedicines(productList);
            setInventoryBatches(batches);
            setInventoryImports(imports);
            const firstActiveShop = result.shops.find(shop => shop.subscriptionStatus === 'ACTIVE');
            if (!selectedShopId && firstActiveShop) setSelectedShopId(firstActiveShop.id);
          }
        }
      } catch (cause) {
        if (active) setError((cause as Error).message);
      }
    }
    load();
    return () => { active = false; };
  }, [user, token, selectedTenantId, isSuperAdmin]);

  const posShopId = posShop?.id || '';
  useEffect(() => {
    if (!canUsePos || page !== 'pos' || !token || !posShopId) return;
    let active = true;
    setSelectedSale(null);
    api<SaleSummary[]>(`/api/v1/pos/sales?shopId=${encodeURIComponent(posShopId)}`, { token })
      .then(sales => { if (active) setRecentSales(sales); })
      .catch(cause => { if (active) setError((cause as Error).message); });
    return () => { active = false; };
  }, [canUsePos, page, posShopId, token]);

  async function refreshWorkspace(tenantId = selectedTenantId) {
    if (isSuperAdmin) {
      if (!tenantId) return;
      setWorkspace(await api<Workspace>(`/api/v1/workspace?tenantId=${encodeURIComponent(tenantId)}`, { token }));
      setTenants(await api<Tenant[]>('/api/v1/tenants', { token }));
    } else {
      setWorkspace(await api<Workspace>('/api/v1/workspace', { token }));
    }
  }

  async function refreshInventory() {
    setInventoryBatches(await api<InventoryBatch[]>('/api/v1/inventory/batches', { token }));
  }

  async function refreshInventoryImports() {
    const tenantQuery = isSuperAdmin ? `?tenantId=${encodeURIComponent(selectedTenantId)}` : '';
    setInventoryImports(await api<InventoryImport[]>(`/api/v1/inventory/batches/imports${tenantQuery}`, { token }));
  }

  async function uploadInventory(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const formElement = event.currentTarget;
    if (!inventoryFile) {
      setError('Choose an .xlsx file to upload.');
      return;
    }
    const shopId = selectedShopId;
    if (!shopId) {
      setError('Select an active shop before uploading inventory.');
      return;
    }
    setError('');
    setNotice('');
    setLoading(true);
    try {
      const imported = await uploadFile<InventoryImport>(
        '/api/v1/inventory/batches/imports', token, inventoryFile, { shopId },
      );
      await Promise.all([refreshInventory(), refreshInventoryImports(), refreshWorkspace()]);
      const tenantQuery = isSuperAdmin ? `?tenantId=${encodeURIComponent(selectedTenantId)}` : '';
      setSelectedImport(await api<InventoryImportDetail>(
        `/api/v1/inventory/batches/imports/${encodeURIComponent(imported.id)}${tenantQuery}`, { token },
      ));
      setInventoryFile(null);
      formElement.reset();
      setNotice(`Imported ${imported.rowCount} rows and ${imported.unitsReceived} units from ${imported.filename}.`);
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function openInventoryImport(importId: string) {
    setError('');
    setLoading(true);
    try {
      const tenantQuery = isSuperAdmin ? `?tenantId=${encodeURIComponent(selectedTenantId)}` : '';
      setSelectedImport(await api<InventoryImportDetail>(
        `/api/v1/inventory/batches/imports/${encodeURIComponent(importId)}${tenantQuery}`, { token },
      ));
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function downloadInventoryTemplate() {
    setError('');
    try {
      await downloadFile('/api/v1/inventory/batches/imports/template', token, 'inventory-import-template.xlsx');
    } catch (cause) {
      setError((cause as Error).message);
    }
  }

  async function submitMedicine(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError('');
    setNotice('');
    setLoading(true);
    try {
      const created = await api<Medicine>('/api/v1/medicines', {
        method: 'POST', token,
        body: { ...medicineForm, gstPercent: Number(medicineForm.gstPercent || 0), barcode: medicineForm.barcode || null },
      });
      setMedicines(await api<Medicine[]>('/api/v1/medicines', { token }));
      setMedicineForm({
        name: '', genericName: '', strength: '', dosageForm: '', packSize: '',
        hsnCode: '', gstPercent: '0', barcode: '', prescriptionRequired: false,
      });
      await refreshWorkspace();
      setNotice(`Product created with barcode ${created.barcode}.`);
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function receiveInventory(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError('');
    setNotice('');
    setLoading(true);
    try {
      await api<InventoryBatch>('/api/v1/inventory/batches', {
        method: 'POST', token,
        body: {
          ...batchForm,
          manufacturingDate: batchForm.manufacturingDate || null,
          purchasePrice: Number(batchForm.purchasePrice),
          sellingPrice: Number(batchForm.sellingPrice),
          mrp: Number(batchForm.mrp),
          gstPercent: Number(batchForm.gstPercent || 0),
          quantity: Number(batchForm.quantity),
        },
      });
      await Promise.all([refreshInventory(), refreshWorkspace()]);
      setBatchForm(current => ({
        ...current, batchNumber: '', manufacturingDate: '', expiryDate: '',
        purchasePrice: '', sellingPrice: '', mrp: '', quantity: '1',
      }));
      setBarcodeLookup(null);
      setNotice('Batch received and stock movement recorded.');
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function lookupScannedBarcode() {
    const shopId = selectedShopId || activeShops[0]?.id;
    if (!shopId) {
      setError('This tenant has no active subscribed shop for barcode lookup.');
      return;
    }
    if (!barcodeInput.trim()) return;
    setError('');
    setNotice('');
    setBarcodeLookup(null);
    try {
      const result = await api<BarcodeLookup>(
        `/api/v1/medicines/barcode/${encodeURIComponent(barcodeInput.trim())}?shopId=${encodeURIComponent(shopId)}`,
        { token },
      );
      setBarcodeLookup(result);
      setBatchForm(current => ({ ...current, shopId, medicineId: result.medicine.id }));
    } catch (cause) {
      setError((cause as Error).message);
    }
  }

  function handleBarcodeKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Enter') {
      event.preventDefault();
      void lookupScannedBarcode();
    }
  }

  function eligiblePosBatches(medicineId: string, shopId = posShopId) {
    const today = new Date().toISOString().slice(0, 10);
    return inventoryBatches
      .filter(batch => batch.shopId === shopId && batch.medicineId === medicineId
        && batch.expiryDate >= today && batch.availableQuantity > 0)
      .sort((left, right) => left.expiryDate.localeCompare(right.expiryDate)
        || left.createdAt.localeCompare(right.createdAt));
  }

  function addToPosCart(medicineId: string, saleUnit: SaleUnit, quantity = 1, batchId?: string) {
    const batch = batchId ? eligiblePosBatches(medicineId).find(entry => entry.id === batchId) : undefined;
    const unitsPerSale = saleUnit === 'TABLET' ? 1
      : batch?.unitsPerPack || medicines.find(entry => entry.id === medicineId)?.unitsPerPack || 1;
    const available = batchId
      ? Math.floor((batch?.availableQuantity || 0) / unitsPerSale)
      : Math.floor(eligiblePosBatches(medicineId).reduce((sum, entry) => sum + entry.availableQuantity, 0)
        / unitsPerSale);
    const currentItem = cart.find(item => item.medicineId === medicineId
      && item.batchId === batchId && item.saleUnit === saleUnit);
    const currentQuantity = currentItem?.quantity || 0;
    if (currentQuantity + quantity > available) {
      setError(batchId
        ? 'The selected quantity exceeds stock available in this batch.'
        : 'The selected quantity exceeds in-date stock available in this shop.');
      return;
    }
    setCart(current => {
      const existing = current.find(item => item.medicineId === medicineId
        && item.batchId === batchId && item.saleUnit === saleUnit);
      return existing
        ? current.map(item => item.medicineId === medicineId
          && item.batchId === batchId && item.saleUnit === saleUnit
          ? { ...item, quantity: item.quantity + quantity } : item)
        : [...current, { medicineId, quantity, saleUnit, ...(batchId ? { batchId } : {}) }];
    });
    setError('');
    setPosSearch('');
  }

  function changeCartQuantity(medicineId: string, batchId: string | undefined, saleUnit: SaleUnit, delta: number) {
    const current = cart.find(item => item.medicineId === medicineId
      && item.batchId === batchId && item.saleUnit === saleUnit);
    if (!current) return;
    if (current.quantity + delta <= 0) {
      setCart(items => items.filter(item => item.medicineId !== medicineId
        || item.batchId !== batchId || item.saleUnit !== saleUnit));
      return;
    }
    addToPosCart(medicineId, saleUnit, delta, batchId);
  }

  function posItemTotal(medicineId: string, quantity: number, saleUnit: SaleUnit, batchId?: string) {
    const unitsPerPack = medicines.find(entry => entry.id === medicineId)?.unitsPerPack || 1;
    const priceFactor = saleUnit === 'TABLET' ? unitsPerPack : 1;
    if (batchId) {
      const batch = eligiblePosBatches(medicineId).find(entry => entry.id === batchId);
      return batch ? quantity * Number(batch.sellingPrice) / priceFactor : 0;
    }
    let remaining = quantity;
    let amount = 0;
    for (const batch of eligiblePosBatches(medicineId)) {
      const unitsPerSale = saleUnit === 'TABLET' ? 1 : batch.unitsPerPack;
      const saleUnits = Math.min(remaining, Math.floor(batch.availableQuantity / unitsPerSale));
      amount += saleUnits * Number(batch.sellingPrice) / (saleUnit === 'TABLET' ? batch.unitsPerPack : 1);
      remaining -= saleUnits;
      if (remaining === 0) break;
    }
    return amount;
  }

  function searchPosBatches(search: string) {
    const query = search.trim().toLocaleLowerCase();
    return inventoryBatches
      .filter(batch => batch.shopId === posShopId && batch.availableQuantity > 0
        && batch.expiryDate >= new Date().toISOString().slice(0, 10))
      .map(batch => ({ batch, medicine: medicines.find(item => item.id === batch.medicineId) }))
      .filter(({ batch, medicine }) => {
        if (!medicine) return false;
        if (!query) return true;
        const searchable = [
          batch.id, batch.batchNumber, medicine.name, medicine.genericName, medicine.strength,
          medicine.dosageForm, medicine.packSize, medicine.hsnCode, medicine.barcode,
        ].filter(Boolean).join(' ').toLocaleLowerCase();
        return searchable.includes(query);
      })
      .sort((left, right) => left.batch.expiryDate.localeCompare(right.batch.expiryDate)
        || left.medicine!.name.localeCompare(right.medicine!.name))
      .slice(0, 30);
  }

  async function addScannedPosProduct() {
    const shopId = posShopId;
    if (!shopId || !posBarcode.trim()) return;
    setError('');
    try {
      const result = await api<BarcodeLookup>(
        `/api/v1/medicines/barcode/${encodeURIComponent(posBarcode.trim())}?shopId=${encodeURIComponent(shopId)}`,
        { token },
      );
      if (result.availableQuantity < 1) {
        setError(`${result.medicine.name} has no in-date stock in this shop.`);
        return;
      }
      addToPosCart(result.medicine.id, result.medicine.unitsPerPack > 1 ? 'STRIP' : 'PACK');
      setPosBarcode('');
    } catch (cause) {
      setError((cause as Error).message);
    }
  }

  function handlePosBarcodeKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Enter') {
      event.preventDefault();
      void addScannedPosProduct();
    }
  }

  async function completePosCheckout(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!posShopId || !cart.length) {
      setError('Select a shop and add at least one product to the cart.');
      return;
    }
    setError('');
    setNotice('');
    setLoading(true);
    try {
      const sale = await api<Sale>('/api/v1/pos/checkout', {
        method: 'POST',
        token,
        body: {
          shopId: posShopId,
          items: cart,
          customerName: posCustomer.name.trim() || null,
          customerPhone: posCustomer.phone.trim() || null,
          paymentMethod,
        },
      });
      setSelectedSale(sale);
      setCart([]);
      setPosCustomer({ name: '', phone: '' });
      const [sales] = await Promise.all([
        api<SaleSummary[]>(`/api/v1/pos/sales?shopId=${encodeURIComponent(posShopId)}`, { token }),
        refreshInventory(),
      ]);
      setRecentSales(sales);
      setNotice(paymentMethod === 'UPI'
        ? 'Sale recorded. Ask the customer to scan the QR code, then verify payment before confirming it.'
        : 'Cash sale completed and receipt is ready to print.');
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function openSale(saleId: string) {
    if (!posShopId) return;
    setError('');
    setLoading(true);
    try {
      setSelectedSale(await api<Sale>(
        `/api/v1/pos/sales/${encodeURIComponent(saleId)}?shopId=${encodeURIComponent(posShopId)}`, { token },
      ));
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function confirmUpiPayment(sale: Sale) {
    setError('');
    setLoading(true);
    try {
      const confirmed = await api<Sale>(
        `/api/v1/pos/sales/${encodeURIComponent(sale.id)}/confirm-payment?shopId=${encodeURIComponent(sale.shopId)}`,
        { method: 'POST', token },
      );
      setSelectedSale(confirmed);
      setRecentSales(await api<SaleSummary[]>(
        `/api/v1/pos/sales?shopId=${encodeURIComponent(sale.shopId)}`, { token },
      ));
      setNotice('UPI payment marked as received. Confirm the transfer in your payment app before doing this.');
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function cancelPendingUpiSale(sale: Sale) {
    if (!window.confirm(`Cancel unpaid invoice ${sale.invoiceNumber} and return its stock?`)) return;
    setError('');
    setLoading(true);
    try {
      const cancelled = await api<Sale>(
        `/api/v1/pos/sales/${encodeURIComponent(sale.id)}/cancel?shopId=${encodeURIComponent(sale.shopId)}`,
        { method: 'POST', token },
      );
      setSelectedSale(cancelled);
      const [sales] = await Promise.all([
        api<SaleSummary[]>(`/api/v1/pos/sales?shopId=${encodeURIComponent(sale.shopId)}`, { token }),
        refreshInventory(),
      ]);
      setRecentSales(sales);
      setNotice('Unpaid UPI sale cancelled and stock restored.');
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  function printSale(sale: Sale) {
    setPrintingSale(sale);
    window.setTimeout(() => {
      window.print();
      setPrintingSale(null);
    }, 100);
  }

  function printBarcode(medicine: Medicine) {
    setPrintingBarcode(medicine);
    window.setTimeout(() => {
      window.print();
      setPrintingBarcode(null);
    }, 100);
  }

  async function submitLogin(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError('');
    setLoading(true);
    try {
      const result = await api<{ accessToken: string; user: User }>('/api/v1/auth/login', {
        method: 'POST',
        body: { ...login, tenantId: login.tenantId || null },
      });
      setSelectedTenantId('');
      setSelectedShopId('');
      setWorkspace(null);
      setPage('dashboard');
      setToken(result.accessToken);
      setUser(result.user);
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function submitTenant(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError('');
    setNotice('');
    setLoading(true);
    try {
      const created = await api<Tenant>('/api/v1/tenants', { method: 'POST', token, body: tenantForm });
      setTenantForm({ name: '', legalName: '', gstin: '', adminName: '', adminEmail: '', adminPassword: '' });
      const tenantList = await api<Tenant[]>('/api/v1/tenants', { token });
      setTenants(tenantList);
      setSelectedTenantId(created.id);
      setNotice('Tenant and its administrator were created. Add a shop after the administrator signs in.');
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function submitShop(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError('');
    setNotice('');
    setLoading(true);
    try {
      await api<Shop>('/api/v1/shops', {
        method: 'POST', token, body: { ...shopForm, upiVpa: shopForm.upiVpa.trim() || null },
      });
      setShopForm({ name: '', code: '', address: '', upiVpa: '' });
      await refreshWorkspace();
      setNotice('Shop created. It is locked until a Super Admin assigns a subscription.');
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function saveShopPaymentSettings(event: FormEvent<HTMLFormElement>, shopId: string) {
    event.preventDefault();
    setError('');
    setNotice('');
    setLoading(true);
    try {
      await api<Shop>(`/api/v1/shops/${encodeURIComponent(shopId)}/payment-settings`, {
        method: 'PUT', token, body: { upiVpa: shopPaymentForms[shopId] || null },
      });
      await refreshWorkspace();
      setNotice('Shop UPI payment settings updated.');
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function saveSubscription(event: FormEvent<HTMLFormElement>, shopId: string) {
    event.preventDefault();
    const form = subscriptionForms[shopId];
    if (!form) return;
    setError('');
    setNotice('');
    setLoading(true);
    try {
      await api<Shop>(`/api/v1/shops/${shopId}/subscription`, {
        method: 'PUT', token,
        body: { ...form },
      });
      await refreshWorkspace();
      setNotice('Shop subscription updated.');
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function submitMember(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError('');
    setNotice('');
    setLoading(true);
    try {
      if (editingUserId) {
        await api<User>(`/api/v1/users/${editingUserId}`, {
          method: 'PUT', token,
          body: {
            name: memberForm.name, email: memberForm.email, roles: memberForm.roles,
            shopIds: memberForm.shopIds,
          },
        });
        setNotice('User details and roles updated.');
      } else {
        await api<User>('/api/v1/users', { method: 'POST', token, body: memberForm });
        setNotice('Team member created and assigned to your tenant.');
      }
      setEditingUserId(null);
      setMemberForm({ name: '', email: '', password: '', roles: ['PHARMACIST'], shopIds: [] });
      setMembers(await api<User[]>('/api/v1/users', { token }));
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  function editMember(member: User) {
    setEditingUserId(member.id);
    setMemberForm({
      name: member.name, email: member.email, password: '', roles: member.roles as Role[],
      shopIds: member.shopIds,
    });
    setError('');
    setNotice('');
  }

  async function deleteMember(member: User) {
    if (!window.confirm(`Permanently delete ${member.name} (${member.email})? This cannot be undone.`)) return;
    setError('');
    setNotice('');
    setLoading(true);
    try {
      await api<void>(`/api/v1/users/${member.id}`, { method: 'DELETE', token });
      setMembers(await api<User[]>('/api/v1/users', { token }));
      setNotice(`${member.name} was deleted.`);
      if (editingUserId === member.id) {
        setEditingUserId(null);
        setMemberForm({ name: '', email: '', password: '', roles: ['PHARMACIST'], shopIds: [] });
      }
    } catch (cause) {
      setError((cause as Error).message);
    } finally {
      setLoading(false);
    }
  }

  function toggleMemberRole(role: Role) {
    setMemberForm(current => ({
      ...current,
      roles: current.roles.includes(role)
        ? current.roles.filter(existing => existing !== role)
        : [...current.roles, role],
    }));
  }

  function signOut() {
    setToken('');
    setUser(null);
    setTenants([]);
    setMembers([]);
    setWorkspace(null);
    setSelectedTenantId('');
    setSelectedShopId('');
    setPage('dashboard');
    setError('');
    setNotice('');
  }

  if (!user) {
    return <main className="loginPage">
      <form className="loginCard" onSubmit={submitLogin}>
        <div className="brand loginBrand"><div className="brandIcon">✚</div><div><b>MedStock</b><small>PHARMACY CLOUD</small></div></div>
        <p className="eyebrow">WELCOME BACK</p><h1>Sign in</h1>
        <p className="muted">Use your superadmin or tenant account.</p>
        {error && <div className="alert error">{error}</div>}
        <label>Email<input required type="email" autoComplete="username" value={login.email} onChange={e => setLogin({ ...login, email: e.target.value })} /></label>
        <label>Password<input required type="password" autoComplete="current-password" value={login.password} onChange={e => setLogin({ ...login, password: e.target.value })} /></label>
        <label>Tenant ID <span className="muted">(only needed if your email is used by multiple tenants)</span><input value={login.tenantId} onChange={e => setLogin({ ...login, tenantId: e.target.value })} placeholder="Optional" /></label>
        <button className="primary full" disabled={loading}>{loading ? 'Signing in…' : 'Sign in'}</button>
        <div className="demoCredentials"><b>Local demo superadmin</b><span>superadmin@medstock.local</span><span>SuperAdmin123!</span></div>
      </form>
    </main>;
  }

  const navItems: { key: Page; label: string; icon: typeof Store }[] = [
    { key: 'dashboard', label: 'Dashboard', icon: BarChart3 },
    { key: 'shops', label: 'Shops', icon: Store },
    ...(canUsePos ? [{ key: 'pos' as Page, label: 'Point of sale', icon: ShoppingCart }] : []),
    { key: 'products', label: 'Products & Barcodes', icon: Barcode },
    { key: 'inventory', label: 'Inventory', icon: Package },
    { key: 'reports', label: 'Reports & Insights', icon: ClipboardList },
    ...(!isSuperAdmin && isTenantAdmin ? [{ key: 'team' as Page, label: 'Users & Roles', icon: Users }] : []),
    ...(isSuperAdmin ? [{ key: 'tenants' as Page, label: 'Tenants', icon: Building2 }] : []),
  ];

  return <>
  <div className="shell">
    <aside className="sidebar">
      <div className="brand"><div className="brandIcon">✚</div><div><b>MedStock</b><small>PHARMACY CLOUD</small></div></div>
      <div className="tenant"><Building2 size={17} /><span><b>{isSuperAdmin ? workspace?.tenantName || 'Platform admin' : user.tenantName}</b><small>{isSuperAdmin ? 'Tenant overview' : 'Tenant workspace'}</small></span></div>
      <small className="section">WORKSPACE</small>
      {navItems.map(item => {
        const Icon = item.icon;
        return <button key={item.key} className={`nav ${page === item.key ? 'active' : ''}`} onClick={() => { setPage(item.key); setError(''); setNotice(''); }}>
          <Icon size={18} />{item.label}
        </button>;
      })}
      <div className="sideBottom"><ShieldCheck size={17} /> {user.roles.map(roleLabel).join(', ')} <span className="online" /></div>
    </aside>
    <main className="main">
      <header><div className="headerContext"><span className="crumb">Workspace / </span><b>{navItems.find(item => item.key === page)?.label}</b></div>
        <div className="profile">
          {isSuperAdmin && <label className="tenantSelect"><span>Tenant</span><select aria-label="Select tenant" value={selectedTenantId} onChange={e => { setSelectedTenantId(e.target.value); setError(''); }}>
            {!tenants.length && <option value="">No tenants available</option>}
            {tenants.map(tenant => <option key={tenant.id} value={tenant.id}>{tenant.name}</option>)}
          </select></label>}
          <div className="avatar">{user.name.slice(0, 2).toUpperCase()}</div><span><b>{user.name}</b><small>{user.email}</small></span>
          <button className="iconButton" title="Sign out" onClick={signOut}><LogOut size={17} /></button>
        </div>
      </header>
      <section className="content">
        <div className="welcome"><div><p className="eyebrow">{isSuperAdmin ? 'PLATFORM MANAGEMENT' : 'TENANT MANAGEMENT'}</p>
          <h1>{page === 'dashboard' ? 'Dashboard' : page === 'shops' ? 'Shops' : page === 'pos' ? 'Point of sale' : page === 'products' ? 'Products & Barcodes' : page === 'inventory' ? 'Inventory' : page === 'reports' ? 'Reports & Insights' : page === 'team' ? 'Users & Roles' : 'Tenants'}</h1>
          <p className="muted">{isSuperAdmin ? 'Review tenant performance and manage each shop subscription.' : `Workspace overview for ${workspace?.tenantName || user.tenantName || 'your organization'}.`}</p>
        </div><span className="tag">● Connected</span></div>
        {error && <div className="alert error">{error}</div>}
        {notice && <div className="alert success">{notice}</div>}

        {(page === 'dashboard' || page === 'reports') && workspace && <>
          <div className="stats">
            <div className="stat"><small>Shops</small><strong>{workspace.shopCount}</strong><span>In this organization</span></div>
            <div className="stat"><small>Active shops</small><strong>{workspace.activeShopCount}</strong><span>Subscription currently active</span></div>
            <div className="stat"><small>Locked shops</small><strong>{workspace.lockedShopCount}</strong><span>Expired, pending or not subscribed</span></div>
            <div className="stat"><small>Medicines</small><strong>{workspace.medicineCount}</strong><span>Catalog records</span></div>
            <div className="stat"><small>Stock units</small><strong>{workspace.stockUnits}</strong><span>Across all shops</span></div>
            <div className="stat"><small>Expiring batches</small><strong>{workspace.expiringBatchCount}</strong><span>Expiring within 90 days</span></div>
          </div>
          <div className="grid insightGrid">
            <div className="panel"><div className="panelHead"><div><h3>Shop subscription report</h3><p className="muted">Subscription and access status by shop</p></div></div>
              {workspace.shops.length ? <div className="records">{workspace.shops.map(shop => <article className="record" key={shop.id}>
                <div className="recordIcon"><Store size={18} /></div><div className="recordInfo"><b>{shop.name}</b><span>Code: {shop.code}</span><small>{shop.planName || 'No plan assigned'}{shop.expiresOn ? ` · Expires ${shop.expiresOn}` : ''}</small></div>
                <span className={`statusPill ${shop.subscriptionStatus.toLowerCase()}`}>{shop.subscriptionStatus}</span>
              </article>)}</div> : <div className="empty compactEmpty"><div className="emptyIcon"><Store size={25} /></div><b>No shops added</b><p className="muted">Add shops to start managing your locations.</p></div>}
            </div>
            <div className="panel"><div className="panelHead"><div><h3>Inventory insights</h3><p className="muted">Batches with stock expiring in the next 90 days</p></div></div>
              {workspace.expiringBatches.length ? <div className="records">{workspace.expiringBatches.map((batch, index) => <article className="record" key={`${batch.shopId}-${batch.batchNumber}-${index}`}>
                <div className="recordIcon warningIcon">!</div><div className="recordInfo"><b>{batch.medicineName}</b><span>{batch.shopName} · Batch {batch.batchNumber}</span><small>Expires {batch.expiryDate} · {batch.availableQuantity} units</small></div>
              </article>)}</div> : <div className="empty compactEmpty"><div className="emptyIcon"><ClipboardList size={25} /></div><b>No upcoming expiries</b><p className="muted">No stocked batches expire within 90 days.</p></div>}
            </div>
          </div>
        </>}
        {isSuperAdmin && (page === 'dashboard' || page === 'reports') && !workspace && <div className="panel empty"><div className="emptyIcon"><Building2 size={25} /></div><b>{tenants.length ? 'Select a tenant' : 'No tenants yet'}</b><p className="muted">{tenants.length ? 'Choose a tenant above to view its dashboard.' : 'Create a tenant to begin.'}</p></div>}

        {page === 'pos' && canUsePos && <div className="posLayout">
          {!posShops.length
            ? <div className="panel empty"><div className="emptyIcon"><ShoppingCart size={25} /></div><b>No active shop assigned</b>
              <p className="muted">Ask a Tenant Admin to activate a shop subscription and assign this account to it.</p></div>
            : <>
              <section className="panel posProductPanel">
                <div className="panelHead"><div><h3><ShoppingCart size={17} /> Add products</h3>
                  <p className="muted">Scan a barcode or search the in-stock catalog. Stock is deducted by earliest expiry.</p></div>
                  <label className="posShopPicker">Shop<select value={posShopId} onChange={event => {
                    setSelectedShopId(event.target.value);
                    setCart([]);
                    setSelectedSale(null);
                  }}>{posShops.map(shop => <option key={shop.id} value={shop.id}>{shop.name}</option>)}</select></label>
                </div>
                <div className="posScanRow">
                  <input aria-label="Scan product barcode for sale" placeholder="Scan barcode and press Enter"
                    value={posBarcode} onChange={event => setPosBarcode(event.target.value)}
                    onKeyDown={handlePosBarcodeKeyDown} />
                  <button className="primary" type="button" disabled={!posBarcode.trim()}
                    onClick={() => void addScannedPosProduct()}><Barcode size={15} /> Scan</button>
                </div>
                <div className="posSearchRow">
                  <Search size={17} />
                  <input aria-label="Search products and batches"
                    placeholder="Search by batch ID/number, product, generic, strength, form, pack size or barcode"
                    value={posSearch} onChange={event => setPosSearch(event.target.value)} />
                </div>
                <div className="posSearchResults" aria-live="polite">
                  <div className="posSearchResultsHead">
                    <b>{posSearch.trim() ? 'Matching batches' : 'Available batches'}</b>
                    <small>{searchPosBatches(posSearch).length} shown · up to 30</small>
                  </div>
                  {searchPosBatches(posSearch).length ? <div className="posBatchResults">
                    {searchPosBatches(posSearch).map(({ batch, medicine }) => <article className="posBatchResult" key={batch.id}>
                      <div className="posBatchResultInfo">
                        <b>{medicine?.name}{medicine?.strength ? ` · ${medicine.strength}` : ''}</b>
                        <span>{[medicine?.genericName, medicine?.dosageForm, medicine?.packSize].filter(Boolean).join(' · ') || 'No additional description'}</span>
                        <small>Batch {batch.batchNumber} · ID {batch.id} · Barcode {medicine?.barcode || 'Not set'}</small>
                        <small>Expires {batch.expiryDate} · {batch.availableQuantity} {batch.unitsPerPack > 1 ? 'tablets' : 'packs'} in stock
                          {batch.unitsPerPack > 1 ? ` · ${batch.unitsPerPack} tablets per strip` : ''}</small>
                      </div>
                      <div className="posUnitActions">
                        {batch.unitsPerPack > 1 ? <>
                          <button className="secondary" type="button"
                            onClick={() => addToPosCart(batch.medicineId, 'STRIP', 1, batch.id)}>
                            <Plus size={14} /> Add 1 strip · ₹{Number(batch.sellingPrice).toFixed(2)}
                          </button>
                          <button className="secondary" type="button"
                            onClick={() => addToPosCart(batch.medicineId, 'TABLET', 1, batch.id)}>
                            <Plus size={14} /> Add 1 tablet · ₹{(Number(batch.sellingPrice) / batch.unitsPerPack).toFixed(2)}
                          </button>
                        </> : <button className="secondary" type="button"
                          onClick={() => addToPosCart(batch.medicineId, 'PACK', 1, batch.id)}>
                          <Plus size={14} /> Add pack · ₹{Number(batch.sellingPrice).toFixed(2)}
                        </button>}
                      </div>
                    </article>)}
                  </div> : <div className="posNoResults">No in-date stock matched. Try a product name, batch ID/number, or barcode.</div>}
                </div>
                <div className="posSelectedInfo">
                  <span>{posShop?.name}</span>
                  <small>{posShop?.upiVpa ? `UPI enabled · ${posShop.upiVpa}` : 'Cash payments enabled · add a shop UPI ID to accept UPI'}</small>
                </div>
              </section>

              <form className="panel posCartPanel" onSubmit={completePosCheckout}>
                <div className="panelHead"><div><h3>Current bill</h3><p className="muted">{cart.length} products in cart</p></div></div>
                {cart.length ? <div className="tableWrap"><table className="dataTable posCartTable">
                  <thead><tr><th>Product</th><th>Qty</th><th>Amount</th><th></th></tr></thead>
                  <tbody>{cart.map(item => {
                    const medicine = medicines.find(entry => entry.id === item.medicineId);
                    const selectedBatch = item.batchId
                      ? eligiblePosBatches(item.medicineId).find(batch => batch.id === item.batchId)
                      : null;
                    const unitsPerSale = item.saleUnit === 'TABLET' ? 1 : medicine?.unitsPerPack || 1;
                    const stock = item.batchId ? selectedBatch?.availableQuantity || 0
                      : eligiblePosBatches(item.medicineId).reduce((sum, batch) => sum + batch.availableQuantity, 0);
                    return <tr key={`${item.medicineId}-${item.batchId || 'fefo'}-${item.saleUnit}`}>
                      <td><b>{medicine?.name || 'Product'}</b><small>{medicine?.strength || medicine?.dosageForm || ''}</small>
                        <small>{selectedBatch ? `Batch ${selectedBatch.batchNumber}` : 'FEFO batch allocation'}</small>
                        <small>Sold by {item.saleUnit.toLowerCase()} · ₹{posItemTotal(
                          item.medicineId, 1, item.saleUnit, item.batchId,
                        ).toFixed(2)} each</small></td>
                      <td><div className="qtyControls">
                        <button type="button" aria-label="Decrease quantity" onClick={() => changeCartQuantity(item.medicineId, item.batchId, item.saleUnit, -1)}><Minus size={13} /></button>
                        <span>{item.quantity} {item.saleUnit.toLowerCase()}{item.quantity === 1 ? '' : 's'}</span>
                        <button type="button" aria-label="Increase quantity" disabled={item.quantity >= Math.floor(stock / unitsPerSale)}
                          onClick={() => changeCartQuantity(item.medicineId, item.batchId, item.saleUnit, 1)}><Plus size={13} /></button>
                      </div></td>
                      <td>₹{posItemTotal(item.medicineId, item.quantity, item.saleUnit, item.batchId).toFixed(2)}</td>
                      <td><button className="iconButton dangerText" type="button" aria-label="Remove product"
                        onClick={() => setCart(items => items.filter(entry => entry.medicineId !== item.medicineId
                          || entry.batchId !== item.batchId || entry.saleUnit !== item.saleUnit))}>
                        <Trash2 size={15} /></button></td>
                    </tr>;
                  })}</tbody>
                </table></div> : <div className="empty posEmpty"><div className="emptyIcon"><ShoppingCart size={23} /></div>
                  <b>Cart is empty</b><p className="muted">Scan a barcode or add an in-stock product to start a bill.</p></div>}
                <div className="posCustomerFields">
                  <label>Customer name<input maxLength={160} value={posCustomer.name}
                    onChange={event => setPosCustomer({ ...posCustomer, name: event.target.value })} /></label>
                  <label>Phone<input type="tel" maxLength={30} value={posCustomer.phone}
                    onChange={event => setPosCustomer({ ...posCustomer, phone: event.target.value })} /></label>
                </div>
                <div className="posPaymentRow">
                  <label>Payment method<select value={paymentMethod}
                    onChange={event => setPaymentMethod(event.target.value as 'CASH' | 'UPI')}>
                    <option value="CASH">Cash</option><option value="UPI" disabled={!posShop?.upiVpa}>UPI QR</option>
                  </select></label>
                  <div className="posTotal"><small>Amount due</small><strong>₹{cart.reduce(
                    (total, item) => total + posItemTotal(item.medicineId, item.quantity, item.saleUnit, item.batchId), 0,
                  ).toFixed(2)}</strong></div>
                </div>
                {paymentMethod === 'UPI' && !posShop?.upiVpa && <div className="alert error">Tenant Admin must configure a UPI ID for this shop before UPI checkout.</div>}
                <button className="primary full" disabled={loading || !cart.length || !posShopId
                  || (paymentMethod === 'UPI' && !posShop?.upiVpa)}>
                  {loading ? 'Processing…' : paymentMethod === 'UPI' ? 'Create UPI QR and sale' : 'Complete cash sale'}
                </button>
              </form>

              {selectedSale && <section className="panel posReceiptPanel">
                <div className="panelHead"><div><h3>Receipt · {selectedSale.invoiceNumber}</h3>
                  <p className="muted">{new Date(selectedSale.createdAt).toLocaleString()} · {selectedSale.paymentMethod} · {selectedSale.paymentStatus}</p>
                </div><button type="button" className="secondary" onClick={() => printSale(selectedSale)}>Print receipt</button></div>
                <div className="tableWrap"><table className="dataTable">
                  <thead><tr><th>Product / batch</th><th>Qty</th><th>Unit price</th><th>Total</th></tr></thead>
                  <tbody>{selectedSale.items.map(item => <tr key={item.id}>
                    <td><b>{item.productName}</b><small>Batch {item.batchNumber}</small>
                      <small>{item.unitsPerSale > 1 ? `${item.unitsPerSale} tablets per ${item.saleUnit.toLowerCase()}` : ''}</small></td>
                    <td>{item.quantity} {item.saleUnit.toLowerCase()}{item.quantity === 1 ? '' : 's'}</td>
                    <td>₹{Number(item.unitPrice).toFixed(2)}</td>
                    <td>₹{Number(item.lineTotal).toFixed(2)}</td>
                  </tr>)}</tbody>
                </table></div>
                <div className="receiptTotals"><span>Subtotal (excl. GST) <b>₹{Number(selectedSale.subtotal).toFixed(2)}</b></span>
                  <span>GST included <b>₹{Number(selectedSale.taxAmount).toFixed(2)}</b></span>
                  <strong>Total <b>₹{Number(selectedSale.totalAmount).toFixed(2)}</b></strong></div>
                {selectedSale.paymentStatus === 'PENDING' && selectedSale.upiUri && <div className="upiPayment">
                  <div><h4>Scan to pay with UPI</h4><p className="muted">{posShop?.upiVpa} · ₹{Number(selectedSale.totalAmount).toFixed(2)}</p>
                    <a href={selectedSale.upiUri}>Open UPI app</a></div>
                  <QRCodeSVG value={selectedSale.upiUri} size={160} level="M" />
                  <div className="upiActions"><button className="primary" type="button" disabled={loading}
                      onClick={() => void confirmUpiPayment(selectedSale)}><Check size={15} /> Mark payment received</button>
                    <button className="secondary" type="button" disabled={loading}
                      onClick={() => void cancelPendingUpiSale(selectedSale)}>Cancel and restore stock</button></div>
                </div>}
              </section>}

              <section className="panel posSalesPanel">
                <div className="panelHead"><div><h3>Recent sales</h3><p className="muted">Latest 30 receipts for {posShop?.name}</p></div></div>
                {recentSales.length ? <div className="tableWrap"><table className="dataTable">
                  <thead><tr><th>Invoice</th><th>Time</th><th>Customer</th><th>Payment</th><th>Total</th><th></th></tr></thead>
                  <tbody>{recentSales.map(sale => <tr key={sale.id}>
                    <td>{sale.invoiceNumber}</td><td>{new Date(sale.createdAt).toLocaleString()}</td>
                    <td>{sale.customerName || 'Walk-in'}</td>
                    <td>{sale.paymentMethod} · {sale.paymentStatus}</td>
                    <td>₹{Number(sale.totalAmount).toFixed(2)}</td>
                    <td><button type="button" className="textButton" disabled={loading}
                      onClick={() => void openSale(sale.id)}>View / Print</button></td>
                  </tr>)}</tbody>
                </table></div> : <div className="empty posEmpty"><b>No sales recorded yet</b></div>}
              </section>
            </>}
        </div>}

        {page === 'products' && <div className="managementGrid">
          {canManageStock && <form className="panel formPanel" onSubmit={submitMedicine}>
            <h3><Plus size={18} /> Add product</h3>
            <label>Product name<input required maxLength={220} value={medicineForm.name} onChange={e => setMedicineForm({ ...medicineForm, name: e.target.value })} /></label>
            <label>Generic name<input maxLength={220} value={medicineForm.genericName} onChange={e => setMedicineForm({ ...medicineForm, genericName: e.target.value })} /></label>
            <div className="twoFields">
              <label>Strength<input maxLength={80} placeholder="e.g. 500 mg" value={medicineForm.strength} onChange={e => setMedicineForm({ ...medicineForm, strength: e.target.value })} /></label>
              <label>Dosage form<input maxLength={80} placeholder="Tablet, syrup…" value={medicineForm.dosageForm} onChange={e => setMedicineForm({ ...medicineForm, dosageForm: e.target.value })} /></label>
            </div>
            <div className="twoFields">
              <label>Pack size<input maxLength={80} placeholder="e.g. Strip of 10 tablets" value={medicineForm.packSize} onChange={e => setMedicineForm({ ...medicineForm, packSize: e.target.value })} /></label>
              <label>GST %<input required type="number" min="0" step="0.01" value={medicineForm.gstPercent} onChange={e => setMedicineForm({ ...medicineForm, gstPercent: e.target.value })} /></label>
            </div>
            <label>HSN code<input maxLength={20} value={medicineForm.hsnCode} onChange={e => setMedicineForm({ ...medicineForm, hsnCode: e.target.value })} /></label>
            <label>Existing barcode <span className="muted">(optional; leave blank to generate one)</span><input maxLength={100} value={medicineForm.barcode} onChange={e => setMedicineForm({ ...medicineForm, barcode: e.target.value })} /></label>
            <label className="inlineCheck"><input type="checkbox" checked={medicineForm.prescriptionRequired} onChange={e => setMedicineForm({ ...medicineForm, prescriptionRequired: e.target.checked })} /> Prescription required</label>
            <button className="primary full" disabled={loading}>{loading ? 'Saving…' : 'Save product and barcode'}</button>
          </form>}
          <div className="panel listPanel productListPanel">
            <div className="panelHead"><div><h3>Product catalog</h3><p className="muted">{medicines.length} saved products · tenant-wide catalog</p></div></div>
            {medicines.length ? <div className="records">{medicines.map(medicine => <article className="productRecord" key={medicine.id}>
              <div className="recordIcon"><Barcode size={18} /></div>
              <div className="recordInfo"><b>{medicine.name}{medicine.strength ? ` · ${medicine.strength}` : ''}</b>
                <span>{[medicine.genericName, medicine.dosageForm, medicine.packSize].filter(Boolean).join(' · ') || 'Product details not set'}</span>
                <small>{medicine.barcode} · {medicine.barcodeType}{medicine.prescriptionRequired ? ' · Prescription required' : ''}</small>
              </div>
              <button type="button" className="secondary printButton" onClick={() => printBarcode(medicine)}>Print label</button>
            </article>)}</div> : <div className="empty"><div className="emptyIcon"><Barcode size={25} /></div><b>No products yet</b><p className="muted">Add products to generate barcodes and receive stock.</p></div>}
          </div>
        </div>}

        {page === 'inventory' && <div className="inventoryLayout">
          <div className="panel scannerPanel">
            <div><h3><Search size={17} /> Scan product barcode</h3><p className="muted">Use a USB/Bluetooth scanner or type a code and press Enter.</p></div>
            <div className="scanControls"><input autoFocus aria-label="Scan or enter product barcode" placeholder="Scan barcode and press Enter" value={barcodeInput}
              onChange={e => setBarcodeInput(e.target.value)} onKeyDown={handleBarcodeKeyDown} />
              <button className="primary" type="button" disabled={!barcodeInput.trim()} onClick={() => void lookupScannedBarcode()}>Look up</button>
            </div>
            {barcodeLookup && <div className="scanResult">
              <div className="recordIcon"><Barcode size={18} /></div><div className="recordInfo"><b>{barcodeLookup.medicine.name}</b>
                <span>{[barcodeLookup.medicine.strength, barcodeLookup.medicine.dosageForm, barcodeLookup.medicine.packSize].filter(Boolean).join(' · ')}</span>
                <small>{barcodeLookup.availableQuantity} eligible units in selected shop{barcodeLookup.sellingPrice != null ? ` · FEFO price ₹${Number(barcodeLookup.sellingPrice).toFixed(2)}` : ' · No in-date stock'}</small>
              </div>
            </div>}
          </div>
          {canManageStock && <section className="panel inventoryImportPanel">
            <div className="panelHead importPanelHead">
              <div><h3><FileSpreadsheet size={18} /> Upload inventory from Excel</h3>
                <p className="muted">Upload an .xlsx file to add products and receive their batches. The whole file is rejected if any row is invalid.</p>
              </div>
              <button className="secondary templateButton" type="button" onClick={() => void downloadInventoryTemplate()}>
                <Download size={15} /> Download template
              </button>
            </div>
            {!activeShops.length && <div className="alert error">There is no active subscribed shop to receive this inventory.</div>}
            <form className="importControls" onSubmit={uploadInventory}>
              <label>Receiving shop<select required disabled={!activeShops.length} value={selectedShopId}
                onChange={event => setSelectedShopId(event.target.value)}>
                <option value="">Select an active shop</option>{activeShops.map(shop =>
                  <option key={shop.id} value={shop.id}>{shop.name}</option>)}
              </select></label>
              <label>Excel workbook<input required type="file" accept=".xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                onChange={event => setInventoryFile(event.target.files?.[0] || null)} /></label>
              <button className="primary" disabled={loading || !inventoryFile || !activeShops.length}>
                <Upload size={15} /> {loading ? 'Uploading…' : 'Upload and import'}
              </button>
            </form>
            <p className="importHelp">You can use the standard template or columns such as Medicine Name, Expiry Date, MRP, Buying Price, Sell Price, GST%, Price after GST, Pack Size, Batch Number and Quantity. Batch Number and Quantity are required for stock tracking. Price after GST is used as the checkout price when present; otherwise Sell Price is used. Dates may be Excel dates, YYYY-MM-DD or DD-MM-YYYY. For tablet products, quantity is strips received and prices are per strip; inventory converts strips to tablets. Barcode and other product details are optional.</p>
          </section>}
          <div className="managementGrid inventoryGrid">
            {canManageStock && <form className="panel formPanel" onSubmit={receiveInventory}>
              <h3><Package size={18} /> Receive stock</h3>
              {!activeShops.length && <div className="alert error">There is no active subscribed shop. Ask your Super Admin to activate a shop subscription before receiving inventory.</div>}
              <label>Shop<select required disabled={!activeShops.length} value={batchForm.shopId || selectedShopId} onChange={e => {
                setSelectedShopId(e.target.value);
                setBatchForm({ ...batchForm, shopId: e.target.value });
                setBarcodeLookup(null);
              }}><option value="">Select an active shop</option>{activeShops.map(shop => <option key={shop.id} value={shop.id}>{shop.name}</option>)}</select></label>
              <label>Product<select required value={batchForm.medicineId} onChange={e => setBatchForm({ ...batchForm, medicineId: e.target.value })}>
                <option value="">Select product</option>{medicines.map(medicine => <option key={medicine.id} value={medicine.id}>{medicine.name}{medicine.strength ? ` · ${medicine.strength}` : ''}</option>)}
              </select></label>
              <label>Batch number<input required maxLength={100} value={batchForm.batchNumber} onChange={e => setBatchForm({ ...batchForm, batchNumber: e.target.value })} /></label>
              <div className="twoFields">
                <label>Manufactured<input type="date" value={batchForm.manufacturingDate} onChange={e => setBatchForm({ ...batchForm, manufacturingDate: e.target.value })} /></label>
                <label>Expires<input required type="date" value={batchForm.expiryDate} onChange={e => setBatchForm({ ...batchForm, expiryDate: e.target.value })} /></label>
              </div>
              <div className="twoFields">
                <label>Purchase price per {receiveUnit}<input required type="number" min="0.01" step="0.01" value={batchForm.purchasePrice} onChange={e => setBatchForm({ ...batchForm, purchasePrice: e.target.value })} /></label>
                <label>Selling price per {receiveUnit}<input required type="number" min="0.01" step="0.01" value={batchForm.sellingPrice} onChange={e => setBatchForm({ ...batchForm, sellingPrice: e.target.value })} /></label>
              </div>
              <div className="twoFields">
                <label>MRP per {receiveUnit}<input required type="number" min="0.01" step="0.01" value={batchForm.mrp} onChange={e => setBatchForm({ ...batchForm, mrp: e.target.value })} /></label>
                <label>GST %<input required type="number" min="0" step="0.01" value={batchForm.gstPercent} onChange={e => setBatchForm({ ...batchForm, gstPercent: e.target.value })} /></label>
              </div>
              <label>Quantity{(receivingMedicine?.unitsPerPack || 1) > 1
                ? ` (${receiveUnit}s of ${receivingMedicine?.unitsPerPack} tablets)` : ' (packs)'}
                <input required type="number" min="1" step="1" value={batchForm.quantity}
                  onChange={e => setBatchForm({ ...batchForm, quantity: e.target.value })} /></label>
              <button className="primary full" disabled={loading || !activeShops.length || !medicines.length}>{loading ? 'Saving…' : 'Receive stock'}</button>
            </form>}
            <div className="panel listPanel inventoryListPanel">
              <div className="panelHead"><div><h3>Current batches</h3><p className="muted">{inventoryBatches.length} batches across subscribed shops</p></div>
                <select className="tableFilter" aria-label="Filter inventory by shop" value={selectedShopId} onChange={e => setSelectedShopId(e.target.value)}>
                  <option value="">All active shops</option>{activeShops.map(shop => <option key={shop.id} value={shop.id}>{shop.name}</option>)}
                </select>
              </div>
              {(() => {
                const visibleBatches = inventoryBatches.filter(batch => !selectedShopId || batch.shopId === selectedShopId);
                return visibleBatches.length ? <div className="tableWrap"><table className="dataTable">
                  <thead><tr><th>Product / shop</th><th>Batch</th><th>Expiry</th><th>Available (tablets/packs)</th><th>Purchase / pack</th><th>Sell / MRP per pack</th></tr></thead>
                  <tbody>{visibleBatches.map(batch => <tr key={batch.id}>
                    <td><b>{batch.medicineName}</b><small>{batch.shopName}</small></td>
                    <td>{batch.batchNumber}</td><td>{batch.expiryDate}</td>
                    <td>{batch.availableQuantity} {batch.unitsPerPack > 1 ? 'tablets' : 'packs'}</td>
                    <td>₹{Number(batch.purchasePrice).toFixed(2)}</td><td>₹{Number(batch.sellingPrice).toFixed(2)} / ₹{Number(batch.mrp).toFixed(2)}</td>
                  </tr>)}</tbody>
                </table></div> : <div className="empty"><div className="emptyIcon"><Package size={25} /></div><b>No stock batches</b><p className="muted">Scan a product and receive a batch to add inventory.</p></div>;
              })()}
              <div className="importHistory">
                <div className="panelHead importHistoryHead"><div><h3>Excel upload history</h3>
                  <p className="muted">Successful inventory uploads and the products included in each one.</p>
                </div></div>
                {inventoryImports.length ? <div className="records">
                  {inventoryImports.map(importRecord => <article className="record importRecord" key={importRecord.id}>
                    <div className="recordIcon"><FileSpreadsheet size={18} /></div>
                    <div className="recordInfo"><b>{importRecord.filename}</b>
                      <span>{importRecord.shopName} · {new Date(importRecord.createdAt).toLocaleString()}</span>
                      <small>{importRecord.rowCount} rows · {importRecord.productsCreated} new products · {importRecord.batchesCreated} batches · {importRecord.unitsReceived} units · by {importRecord.importedByName}</small>
                    </div>
                    <button className="secondary viewImportButton" type="button" disabled={loading}
                      onClick={() => void openInventoryImport(importRecord.id)}><Eye size={14} /> View products</button>
                  </article>)}
                </div> : <p className="emptyImportHistory muted">No successful Excel uploads yet.</p>}
                {selectedImport && <div className="importDetail">
                  <div className="panelHead"><div><h4>{selectedImport.upload.filename}</h4>
                    <p className="muted">Products and batches from this specific upload · {selectedImport.items.length} rows</p>
                  </div><button className="textButton" type="button" onClick={() => setSelectedImport(null)}>Close</button></div>
                  {selectedImport.items.length ? <div className="tableWrap"><table className="dataTable">
                    <thead><tr><th>Row</th><th>Product / barcode</th><th>Batch</th><th>Expiry</th><th>Quantity received (strips/packs)</th></tr></thead>
                    <tbody>{selectedImport.items.map(item => <tr key={`${item.spreadsheetRow}-${item.batchNumber}`}>
                      <td>{item.spreadsheetRow}</td><td><b>{item.productName}</b><small>{item.barcode}</small></td>
                      <td>{item.batchNumber}</td><td>{item.expiryDate}</td><td>{item.quantity}</td>
                    </tr>)}</tbody>
                  </table></div> : <p className="muted">This upload has no stored rows.</p>}
                </div>}
              </div>
            </div>
          </div>
        </div>}

        {page === 'shops' && <div className={`managementGrid ${isSuperAdmin ? 'superAdminShopGrid' : ''}`}>
          {isTenantAdmin && <form className="panel formPanel" onSubmit={submitShop}>
            <h3><Plus size={18} /> Add a shop</h3>
            <p className="muted">New shops are locked until a Super Admin assigns an active subscription.</p>
            <label>Shop name<input required maxLength={160} value={shopForm.name} onChange={e => setShopForm({ ...shopForm, name: e.target.value })} /></label>
            <label>Shop code<input required maxLength={40} value={shopForm.code} onChange={e => setShopForm({ ...shopForm, code: e.target.value })} /></label>
            <label>Address<input maxLength={2000} value={shopForm.address} onChange={e => setShopForm({ ...shopForm, address: e.target.value })} /></label>
            <label>Shop UPI ID <span className="muted">(optional, for UPI QR payments)</span><input maxLength={165} placeholder="merchant@bank" value={shopForm.upiVpa} onChange={e => setShopForm({ ...shopForm, upiVpa: e.target.value })} /></label>
            <button className="primary full" disabled={loading}>{loading ? 'Saving…' : 'Create shop'}</button>
          </form>}
          <div className="panel listPanel shopListPanel"><div className="panelHead"><div><h3>{isSuperAdmin ? 'Shops and subscriptions' : 'Your shops'}</h3><p className="muted">{workspace?.shopCount || 0} shops in {workspace?.tenantName || 'this organization'}</p></div></div>
            {workspace?.shops.length ? <div className="records">{workspace.shops.map(shop => {
              const form = subscriptionForms[shop.id] || subscriptionForm(shop);
              return <article className="shopRecord" key={shop.id}>
                <div className="record shopRecordHead"><div className="recordIcon"><Store size={18} /></div><div className="recordInfo"><b>{shop.name}</b><span>Code: {shop.code}</span><small>{shop.address || 'No address set'}</small></div><span className={`statusPill ${shop.subscriptionStatus.toLowerCase()}`}>{shop.subscriptionStatus}</span></div>
                {isTenantAdmin && <form className="shopPaymentForm" onSubmit={event => saveShopPaymentSettings(event, shop.id)}>
                  <label>UPI ID for QR checkout<input maxLength={165} placeholder="merchant@bank"
                    value={shopPaymentForms[shop.id] ?? shop.upiVpa ?? ''}
                    onChange={event => setShopPaymentForms({ ...shopPaymentForms, [shop.id]: event.target.value })} /></label>
                  <button className="secondary" disabled={loading}>{loading ? 'Saving…' : 'Save UPI ID'}</button>
                </form>}
                {isSuperAdmin && <form className="subscriptionForm" onSubmit={event => saveSubscription(event, shop.id)}>
                  <label>Plan<input required maxLength={100} value={form.planName} onChange={e => setSubscriptionForms({ ...subscriptionForms, [shop.id]: { ...form, planName: e.target.value } })} /></label>
                  <label>Starts on<input required type="date" value={form.startsOn} onChange={e => setSubscriptionForms({ ...subscriptionForms, [shop.id]: { ...form, startsOn: e.target.value } })} /></label>
                  <label>Expires on<input required type="date" value={form.expiresOn} onChange={e => setSubscriptionForms({ ...subscriptionForms, [shop.id]: { ...form, expiresOn: e.target.value } })} /></label>
                  <label className="lockToggle"><input type="checkbox" checked={form.locked} onChange={e => setSubscriptionForms({ ...subscriptionForms, [shop.id]: { ...form, locked: e.target.checked } })} /> Manually lock</label>
                  <button className="primary" disabled={loading}>{loading ? 'Saving…' : 'Save subscription'}</button>
                </form>}
              </article>;
            })}</div> : <div className="empty"><div className="emptyIcon"><Store size={25} /></div><b>No shops yet</b><p className="muted">Create a shop to manage subscription and inventory status.</p></div>}
          </div>
        </div>}

        {page === 'team' && !isSuperAdmin && isTenantAdmin && <div className="managementGrid">
          <form className="panel formPanel" onSubmit={submitMember}>
            <h3><Plus size={18} /> {editingUserId ? 'Edit team member' : 'Add team member'}</h3>
            <label>Full name<input required maxLength={160} value={memberForm.name} onChange={e => setMemberForm({ ...memberForm, name: e.target.value })} /></label>
            <label>Email<input required type="email" value={memberForm.email} onChange={e => setMemberForm({ ...memberForm, email: e.target.value })} /></label>
            {!editingUserId && <label>Temporary password<input required type="password" minLength={12} value={memberForm.password} onChange={e => setMemberForm({ ...memberForm, password: e.target.value })} /><small>At least 12 characters.</small></label>}
            <fieldset className="roleChooser"><legend>Roles</legend>{roles.map(role => <label className="roleChoice" key={role}>
              <input type="checkbox" checked={memberForm.roles.includes(role)} onChange={() => toggleMemberRole(role)} />{roleLabel(role)}
            </label>)}</fieldset>
            {!memberForm.roles.includes('ADMIN') && <fieldset className="roleChooser shopChooser"><legend>Assigned shops</legend>
              <p className="muted">Shop Admins and Pharmacists can use POS only at assigned shops.</p>
              {workspace?.shops.length ? workspace.shops.map(shop => <label className="roleChoice" key={shop.id}>
                <input type="checkbox" checked={memberForm.shopIds.includes(shop.id)}
                  onChange={() => setMemberForm(current => ({
                    ...current,
                    shopIds: current.shopIds.includes(shop.id)
                      ? current.shopIds.filter(id => id !== shop.id) : [...current.shopIds, shop.id],
                  }))} />
                {shop.name}
              </label>) : <small>Create a shop before assigning shop-level roles.</small>}
            </fieldset>}
            <button className="primary full" disabled={loading || memberForm.roles.length === 0}>{loading ? 'Saving…' : editingUserId ? 'Save changes' : 'Create user'}</button>
            {editingUserId && <button className="secondary full" type="button" disabled={loading} onClick={() => { setEditingUserId(null); setMemberForm({ name: '', email: '', password: '', roles: ['PHARMACIST'], shopIds: [] }); }}>Cancel editing</button>}
          </form>
          <div className="panel listPanel"><div className="panelHead"><div><h3>Team members</h3><p className="muted">{members.length} users in this tenant</p></div></div>
            {members.length ? <div className="records">{members.map(member => <article className="record" key={member.id}>
              <div className="avatar">{member.name.slice(0, 2).toUpperCase()}</div><div className="recordInfo"><b>{member.name}</b><span>{member.email}</span><small>{member.roles.map(roleLabel).join(', ')}</small></div>
              <div className="userActions"><div className="rolePills">{member.roles.map(role => <span className="rolePill" key={role}>{roleLabel(role)}</span>)}</div>
                <button className="textButton" type="button" onClick={() => editMember(member)}>Edit</button>
                <button className="textButton dangerText" type="button" disabled={loading || member.id === user.id} title={member.id === user.id ? 'You cannot delete your own account' : 'Permanently delete user'} onClick={() => deleteMember(member)}>Delete</button>
              </div>
            </article>)}</div> : <div className="empty"><div className="emptyIcon"><Users size={25} /></div><b>No team members yet</b><p className="muted">Create user accounts and assign pharmacy roles.</p></div>}
          </div>
        </div>}
        {page === 'team' && !isSuperAdmin && !isTenantAdmin && <div className="panel empty">
          <div className="emptyIcon"><ShieldCheck size={25} /></div><b>Administrator access required</b>
          <p className="muted">Sign in with a tenant account that has the ADMIN role to manage users.</p>
        </div>}

        {page === 'tenants' && isSuperAdmin && <div className="managementGrid">
          <form className="panel formPanel" onSubmit={submitTenant}>
            <h3><Plus size={18} /> Create tenant</h3>
            <label>Pharmacy / business name<input required maxLength={160} value={tenantForm.name} onChange={e => setTenantForm({ ...tenantForm, name: e.target.value })} /></label>
            <label>Legal name<input maxLength={200} value={tenantForm.legalName} onChange={e => setTenantForm({ ...tenantForm, legalName: e.target.value })} /></label>
            <label>GSTIN<input maxLength={15} value={tenantForm.gstin} onChange={e => setTenantForm({ ...tenantForm, gstin: e.target.value })} /></label>
            <div className="formDivider">FIRST TENANT ADMIN</div>
            <label>Administrator name<input required maxLength={160} value={tenantForm.adminName} onChange={e => setTenantForm({ ...tenantForm, adminName: e.target.value })} /></label>
            <label>Administrator email<input required type="email" value={tenantForm.adminEmail} onChange={e => setTenantForm({ ...tenantForm, adminEmail: e.target.value })} /></label>
            <label>Temporary password<input required type="password" minLength={12} value={tenantForm.adminPassword} onChange={e => setTenantForm({ ...tenantForm, adminPassword: e.target.value })} /><small>At least 12 characters.</small></label>
            <button className="primary full" disabled={loading}>{loading ? 'Saving…' : 'Create tenant and admin'}</button>
          </form>
          <div className="panel listPanel"><div className="panelHead"><div><h3>Tenant accounts</h3><p className="muted">{tenants.length} tenants provisioned</p></div></div>
            {tenants.length ? <div className="records">{tenants.map(tenant => <article className="record" key={tenant.id}>
              <div className="recordIcon"><Building2 size={18} /></div><div className="recordInfo"><b>{tenant.name}</b><span>{tenant.legalName || 'Legal name not set'}</span><small>Tenant ID: {tenant.id}</small></div>
              <div className="recordMeta"><b>{tenant.userCount} users</b>{tenant.adminEmail && <small>{tenant.adminEmail}</small>}</div>
            </article>)}</div> : <div className="empty"><div className="emptyIcon"><Building2 size={25} /></div><b>No tenants yet</b><p className="muted">Create a tenant and its first admin to start.</p></div>}
          </div>
        </div>}
      </section>
    </main>
  </div>
  {printingBarcode && <div className="printBarcodeOnly">
    <b>{printingBarcode.name}</b>
    {printingBarcode.strength && <span>{printingBarcode.strength}</span>}
    <BarcodeSymbol value={printingBarcode.barcode} />
    <small>{printingBarcode.barcode}</small>
  </div>}
  {printingSale && <div className="printReceiptOnly">
    <h2>{printingSale.shopName}</h2>
    <strong>{printingSale.invoiceNumber}</strong>
    <small>{new Date(printingSale.createdAt).toLocaleString()}</small>
    {printingSale.customerName && <small>Customer: {printingSale.customerName}</small>}
    {printingSale.customerPhone && <small>Phone: {printingSale.customerPhone}</small>}
    <table><thead><tr><th>Item</th><th>Qty</th><th>Amount</th></tr></thead>
      <tbody>{printingSale.items.map(item => <tr key={item.id}>
        <td>{item.productName}<small>Batch {item.batchNumber}</small></td>
        <td>{item.quantity} {item.saleUnit.toLowerCase()}{item.quantity === 1 ? '' : 's'}</td>
        <td>₹{Number(item.lineTotal).toFixed(2)}</td>
      </tr>)}</tbody>
    </table>
    <div><span>Subtotal (excl. GST)</span><b>₹{Number(printingSale.subtotal).toFixed(2)}</b></div>
    <div><span>GST included</span><b>₹{Number(printingSale.taxAmount).toFixed(2)}</b></div>
    <div className="printGrandTotal"><span>Total</span><b>₹{Number(printingSale.totalAmount).toFixed(2)}</b></div>
    <small>Payment: {printingSale.paymentMethod} · {printingSale.paymentStatus}</small>
    {printingSale.paymentStatus === 'PENDING' && printingSale.upiUri
      && <QRCodeSVG value={printingSale.upiUri} size={145} level="M" />}
    <small>Thank you</small>
  </div>}
  </>;
}

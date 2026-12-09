// Owner booking persistence. Load this file AFTER the existing owner.html inline scripts.
async function ownerFetch(url, options = {}) {
    const headers = new Headers(options.headers);
    const method = (options.method || 'GET').toUpperCase();
    if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
        const response = await fetch('/api/owner/csrf', { cache: 'no-store' });
        if (!response.ok || response.redirected) throw new Error('Sign in as owner again.');
        const csrf = await response.json();
        headers.set(csrf.headerName, csrf.token);
    }
    return fetch(url, { ...options, headers, credentials: 'same-origin' });
}

(function () {
    'use strict';
    const base = '/api/owner/bookings';
    const get = id => document.getElementById(id);
    const val = id => (get(id)?.value || '').trim();
    const num = id => Number(val(id)) || 0;
    const read = key => JSON.parse(localStorage.getItem(key) || '[]');

    async function api(url, options = {}) {
        const response = await ownerFetch(url, {
            credentials: 'same-origin',
            ...options,
            headers: { 'Content-Type': 'application/json', ...(options.headers || {}) }
        });
        if (response.redirected) throw new Error('Sign in as owner again.');
        if (!response.ok) {
            if (response.status === 401 || response.status === 403) {
                throw new Error('Owner session expired or access denied. Please sign in again.');
            }
            throw new Error('Server request failed (' + response.status + ')');
        }
        return response.status === 204 ? null : response.json();
    }

    async function refresh() {
        const all = await api(base);
        // Local storage is now only a rendering cache; PostgreSQL is authoritative.
        localStorage.setItem('transportOrders', JSON.stringify(all.filter(o => o.status === 'Pending')));
        localStorage.setItem('approvedOrders', JSON.stringify(all.filter(o => o.status !== 'Pending' && o.status !== 'Cancelled')));
        for (const fn of ['loadPendingRequests', 'updateRecentOrders', 'populateOrdersTable', 'updateDashboardStats', 'renderDirectory']) {
            if (typeof window[fn] === 'function') window[fn]();
        }
    }

    async function run(action) {
        try { await action(); }
        catch (e) { console.error(e); alert(e.message || 'Unable to save changes.'); }
    }

    function findOrder(id) {
        return [...read('transportOrders'), ...read('approvedOrders')].find(order => order.shipmentId === id);
    }

    function selectedValue(id) {
        return val(id) === '__other__' ? val(id + 'Other') : val(id);
    }

    window.saveOrderPaymentStatus = async function (id, status) {
        if (!['paid', 'pending'].includes(status)) throw new Error('Choose Paid or Pending.');
        const orders = await api(base);
        const order = orders.find(item => item.shipmentId === id);
        if (!order) throw new Error('Order not found. Refresh the page and try again.');
        await api(base + '/' + encodeURIComponent(id), {
            method: 'PUT',
            body: JSON.stringify({ ...order, paymentStatus: status === 'paid' ? 'paid' : 'Pending' })
        });
        await refresh();
        if (get('orderDetailsModal')?.style.display === 'block') viewOrderDetails(id);
    };

    window.recordCustomerPayment = async function (event) {
        event.preventDefault();
        const form = event.currentTarget;
        const button = form.querySelector('button[type="submit"]');
        if (button.disabled || !form.reportValidity()) return;

        const id = form.dataset.orderId;
        const feedback = get('customerPaymentFeedback');
        const currencyAmount = Number(form.elements.amount.value).toFixed(2);
        const payment = {
            amount: currencyAmount,
            date: form.elements.date.value,
            method: form.elements.method.value,
            reference: form.elements.reference.value.trim()
        };
        const signature = JSON.stringify(payment);
        if (!form.dataset.paymentId || form.dataset.paymentSignature !== signature) {
            form.dataset.paymentId = crypto.randomUUID();
            form.dataset.paymentSignature = signature;
        }
        payment.id = form.dataset.paymentId;
        button.disabled = true;
        feedback.textContent = 'Saving payment…';
        try {
            await api(base + '/' + encodeURIComponent(id) + '/customer-payments', {
                method: 'POST', body: JSON.stringify(payment)
            });
        } catch (error) {
            feedback.textContent = error.message;
            button.disabled = false;
            return;
        }

        try {
            await refresh();
            viewOrderDetails(id);
            if (typeof reportExport !== 'undefined' && reportExport) {
                await generateWeeklyReport(reportExport.first, reportExport.last);
            }
            feedback.textContent = 'Payment recorded.';
        } catch (error) {
            feedback.textContent = 'Payment saved. Reload this page to see the updated balance.';
            return;
        }
        button.disabled = false;
    };

    window.editOrder = function (id) {
        const order = findOrder(id);
        if (!order) return alert('Order not found. Refresh the page and try again.');
        closeModal('orderDetailsModal');
        showOrderModal(order);
    };

    window.createOwnerOrder = function (event) {
        event.preventDefault();
        const form = get('newOrderForm');
        const button = get('saveOwnerOrder');
        if (button.disabled) return;
        updateOwnerOrderTotal();
        if (!form.reportValidity()) return;
        if (['newOrderMaterial', 'newOrderVehicle', 'newOrderCapacity'].some(id => !selectedValue(id))) {
            return alert('Enter a goods type, vehicle type, and capacity.');
        }

        const id = form.dataset.orderId;
        const existing = id ? findOrder(id) : null;
        if (id && !existing) return alert('Order not found. Close this form and refresh the page.');
        const order = {
            ...existing,
            customerName: val('newOrderCustomer'), customerPhone: val('newOrderPhone'),
            customerEmail: val('newOrderEmail'), companyName: val('newOrderCompany'),
            fromAddress: val('newOrderFrom'), toAddress: val('newOrderTo'),
            deliveryDate: val('newOrderDeliveryDate'), materialType: selectedValue('newOrderMaterial'),
            vehicleType: selectedValue('newOrderVehicle'), vehicleCapacity: selectedValue('newOrderCapacity'),
            specialInstructions: val('newOrderInstructions'),
            paymentStatus: val('newOrderPaymentStatus'), paymentMethod: val('newOrderPaymentMethod'),
            ...(existing && {
                ownerCounterQuote: val('newOrderCounterQuote') === '' ? null : num('newOrderCounterQuote')
            }),
            amount: num('newOrderAmount'), advancePaid: num('newOrderAdvancePaid'),
            driverPayment: val('newOrderDriverPayment') === '' ? null : num('newOrderDriverPayment'),
            directCosts: val('newOrderDirectCosts') === '' ? null : num('newOrderDirectCosts')
        };

        button.disabled = true;
        run(async () => {
            try {
                const url = id ? base + '/' + encodeURIComponent(id) : base;
                const saved = await api(url, { method: id ? 'PUT' : 'POST', body: JSON.stringify(order) });
                closeModal('newOrderModal');
                form.reset();
                await refresh();
                if (typeof reportExport !== 'undefined' && reportExport) {
                    await generateWeeklyReport(reportExport.first, reportExport.last);
                }
                alert('Order ' + saved.shipmentId + ' saved.');
            } finally {
                button.disabled = false;
            }
        });
    };

    window.confirmAssignment = function () {
        const driverId = val('selectedDriverId');
        const orderId = val('orderIdAssign');
        const commission = num('commissionAmount');
        const driver = read('driversData').find(d => d.id === driverId);
        const order = read('transportOrders').find(o => o.shipmentId === orderId);
        if (!driver || !order) return alert('Select an available driver and a pending order.');
        if (!Number.isFinite(commission) || commission < 0) return alert('Enter a valid commission.');
        run(async () => {
            const updated = {
                ...order, status: 'Assigned', assignedDriver: driver.name,
                assignedDriverId: driver.id, assignedVehicle: driver.vehicleNumber,
                commission, assignmentDate: new Date().toLocaleDateString('en-IN')
            };
            await api(base + '/' + encodeURIComponent(orderId), { method: 'PUT', body: JSON.stringify(updated) });
            if (typeof updateDriverStatus === 'function') await updateDriverStatus(driverId, 'assigned');
            await refresh();
            closeModal('assignmentModal');
            alert('Driver assigned and order saved.');
        });
    };

    window.updateOrderStatus = function (id, status) {
        if (!confirm('Change order status to ' + status + '?')) return;
        run(async () => {
            const order = [...read('transportOrders'), ...read('approvedOrders')].find(o => o.shipmentId === id);
            if (!order) throw new Error('Order not found. Refresh the page.');
            const updated = { ...order, status };
            if (status === 'Delivered' && (order.status !== 'Delivered' || !order.deliveredDate)) {
                updated.deliveredDate = new Intl.DateTimeFormat('sv-SE', {
                    timeZone: 'Asia/Kolkata', year: 'numeric', month: '2-digit', day: '2-digit'
                }).format(new Date());
            }
            await api(base + '/' + encodeURIComponent(id), { method: 'PUT', body: JSON.stringify(updated) });
            if (order.assignedDriverId && typeof updateDriverStatus === 'function') {
                if (status === 'In Transit') await updateDriverStatus(order.assignedDriverId, 'intransit');
                if (status === 'Delivered' && read('driversData').some(driver =>
                    driver.id === order.assignedDriverId && ['assigned', 'intransit'].includes(driver.status))) {
                    await updateDriverStatus(order.assignedDriverId, 'available');
                }
            }
            await refresh();
            if (get('orderDetailsModal')?.style.display === 'block' && typeof viewOrderDetails === 'function') viewOrderDetails(id);
            alert('Order status saved.');
        });
    };

    window.rejectPendingOrder = function (id) {
        if (!confirm('Reject this request?')) return;
        run(async () => {
            const order = read('transportOrders').find(o => o.shipmentId === id);
            if (!order) throw new Error('Pending order not found.');
            await api(base + '/' + encodeURIComponent(id), {
                method: 'PUT', body: JSON.stringify({ ...order, status: 'Cancelled' })
            });
            await refresh();
            alert('Request rejected and marked Cancelled in PostgreSQL.');
        });
    };

    window.deleteOrder = function (id) {
        if (!confirm('Permanently delete order ' + id + ' from PostgreSQL?')) return;
        run(async () => {
            const order = [...read('transportOrders'), ...read('approvedOrders')].find(o => o.shipmentId === id);
            await api(base + '/' + encodeURIComponent(id), { method: 'DELETE' });
            if (order?.assignedDriverId && typeof updateDriverStatus === 'function') {
                await updateDriverStatus(order.assignedDriverId, 'available');
            }
            await refresh();
            alert('Order deleted from PostgreSQL.');
        });
    };

    document.addEventListener('DOMContentLoaded', () => {
        const reload = () => refresh().catch(error => console.error('Could not load bookings:', error));
        reload();
        document.addEventListener('visibilitychange', () => {
            if (!document.hidden) reload();
        });
    });
})();
